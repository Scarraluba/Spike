package com.example.domain.trading

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest

data class SpmModelMetadata(
    val modelId: String,
    val modelName: String,
    val symbol: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val filePath: String,
    val fileSizeBytes: Long,
    val epoch: Int,
    val adamStep: Int,
    val learningRate: Double,
    val trainLoss: Double,
    val valLoss: Double,
    val bestValLoss: Double,
    val valAccuracyPct: Double,
    val walkForwardScore: Double,
    val parameterCount: Int,
    val sha256Hex: String,
    val isActive: Boolean
)

data class LoadedSpmModel(
    val metadata: SpmModelMetadata,
    val network: SpikePilotNeuralNet,
    val recoveredFromBackup: Boolean
)

/**
 * Native binary `.spm` custom neural network persistence engine.
 *
 * File layout:
 * - Magic header `"SPM1"` (4 bytes)
 * - Format version `Int` (1)
 * - Architecture (inputDim, dModel, ffnDim, numBlocks, numHeads, seqLen, dropoutRate)
 * - Training state (modelId, modelName, symbol, timestamps, epoch, adamStep, lr, losses, accuracy, wfScore)
 * - Feature names + standardization mean & std vectors
 * - Parameter tensors + Adam first-moment `m` & second-moment `v` tensors
 * - Trailing 32-byte SHA-256 checksum over all preceding bytes
 *
 * Writes atomically to `.spm.tmp` before backing up existing `.spm` to `.spm.bak` and renaming,
 * with automatic `.spm.bak` corruption recovery if primary checksum fails.
 */
object SpmModelStorage {

    private val MAGIC = byteArrayOf('S'.code.toByte(), 'P'.code.toByte(), 'M'.code.toByte(), '1'.code.toByte())
    private const val FORMAT_VERSION = 1

    fun serializeToBytes(
        net: SpikePilotNeuralNet,
        modelId: String,
        modelName: String,
        symbol: String,
        createdAtMs: Long,
        updatedAtMs: Long,
        walkForwardScore: Double
    ): Pair<ByteArray, String> {
        val baos = ByteArrayOutputStream(32_768)
        val dos = DataOutputStream(baos)

        dos.write(MAGIC)
        dos.writeInt(FORMAT_VERSION)

        // Architecture
        dos.writeInt(net.arch.inputDim)
        dos.writeInt(net.arch.dModel)
        dos.writeInt(net.arch.ffnDim)
        dos.writeInt(net.arch.numBlocks)
        dos.writeInt(net.arch.numHeads)
        dos.writeInt(net.arch.seqLen)
        dos.writeDouble(net.arch.dropoutRate)

        // Training metadata
        dos.writeUTF(modelId)
        dos.writeUTF(modelName)
        dos.writeUTF(symbol)
        dos.writeLong(createdAtMs)
        dos.writeLong(updatedAtMs)
        dos.writeInt(net.currentEpoch)
        dos.writeInt(net.adamStep)
        dos.writeDouble(net.currentLr)
        dos.writeDouble(net.lastTrainLoss)
        dos.writeDouble(net.lastValLoss)
        dos.writeDouble(net.bestValLoss)
        dos.writeDouble(net.lastValAccuracyPct)
        dos.writeDouble(walkForwardScore)

        // Feature names & scaler stats
        dos.writeInt(FeatureEngineer.FEATURE_NAMES.size)
        FeatureEngineer.FEATURE_NAMES.forEach { dos.writeUTF(it) }
        writeDoubleArray(dos, net.featureMean)
        writeDoubleArray(dos, net.featureStd)

        // Parameters + Adam moments
        val params = net.allParamArrays()
        dos.writeInt(params.size)
        for (i in params.indices) {
            writeDoubleArray(dos, params[i])
            writeDoubleArray(dos, net.adamM[i])
            writeDoubleArray(dos, net.adamV[i])
        }
        dos.flush()

        val payloadBytes = baos.toByteArray()
        val digest = MessageDigest.getInstance("SHA-256").digest(payloadBytes)
        val fullOut = ByteArray(payloadBytes.size + 32)
        System.arraycopy(payloadBytes, 0, fullOut, 0, payloadBytes.size)
        System.arraycopy(digest, 0, fullOut, payloadBytes.size, 32)
        val hex = digest.joinToString("") { "%02x".format(it) }
        return fullOut to hex
    }

    fun deserializeFromBytes(bytes: ByteArray, filePath: String = "", isActive: Boolean = false): LoadedSpmModel {
        if (bytes.size < 40) throw IllegalArgumentException("Corrupt .spm file: too small")
        val payloadLen = bytes.size - 32
        val payload = bytes.copyOfRange(0, payloadLen)
        val storedDigest = bytes.copyOfRange(payloadLen, bytes.size)
        val computedDigest = MessageDigest.getInstance("SHA-256").digest(payload)
        if (!storedDigest.contentEquals(computedDigest)) {
            throw IllegalStateException("SHA-256 checksum mismatch in .spm file")
        }

        val dis = DataInputStream(ByteArrayInputStream(payload))
        val magic = ByteArray(4)
        dis.readFully(magic)
        if (!magic.contentEquals(MAGIC)) {
            throw IllegalStateException("Invalid .spm magic header")
        }
        val version = dis.readInt()
        if (version != FORMAT_VERSION) {
            throw IllegalStateException("Unsupported .spm version: $version")
        }

        val arch = NeuralNetArchitecture(
            inputDim = dis.readInt(),
            dModel = dis.readInt(),
            ffnDim = dis.readInt(),
            numBlocks = dis.readInt(),
            numHeads = dis.readInt(),
            seqLen = dis.readInt(),
            dropoutRate = dis.readDouble()
        )
        val net = SpikePilotNeuralNet(arch)

        val modelId = dis.readUTF()
        val modelName = dis.readUTF()
        val symbol = dis.readUTF()
        val createdAtMs = dis.readLong()
        val updatedAtMs = dis.readLong()
        net.currentEpoch = dis.readInt()
        net.adamStep = dis.readInt()
        net.currentLr = dis.readDouble()
        net.lastTrainLoss = dis.readDouble()
        net.lastValLoss = dis.readDouble()
        net.bestValLoss = dis.readDouble()
        net.lastValAccuracyPct = dis.readDouble()
        val wfScore = dis.readDouble()

        val featureNameCount = dis.readInt()
        repeat(featureNameCount) { dis.readUTF() }
        net.featureMean = readDoubleArray(dis)
        net.featureStd = readDoubleArray(dis)

        val slotCount = dis.readInt()
        val params = net.allParamArrays()
        if (slotCount != params.size) {
            throw IllegalStateException("Architecture slot count mismatch ($slotCount vs ${params.size})")
        }
        val mList = Array(slotCount) { DoubleArray(0) }
        val vList = Array(slotCount) { DoubleArray(0) }
        for (i in 0 until slotCount) {
            val w = readDoubleArray(dis)
            val m = readDoubleArray(dis)
            val v = readDoubleArray(dis)
            if (w.size != params[i].size) {
                throw IllegalStateException("Tensor shape mismatch at slot $i")
            }
            System.arraycopy(w, 0, params[i], 0, w.size)
            mList[i] = m
            vList[i] = v
        }
        net.adamM = mList
        net.adamV = vList

        val shaHex = storedDigest.joinToString("") { "%02x".format(it) }
        return LoadedSpmModel(
            metadata = SpmModelMetadata(
                modelId = modelId,
                modelName = modelName,
                symbol = symbol,
                createdAtMs = createdAtMs,
                updatedAtMs = updatedAtMs,
                filePath = filePath,
                fileSizeBytes = bytes.size.toLong(),
                epoch = net.currentEpoch,
                adamStep = net.adamStep,
                learningRate = net.currentLr,
                trainLoss = net.lastTrainLoss,
                valLoss = net.lastValLoss,
                bestValLoss = net.bestValLoss,
                valAccuracyPct = net.valAccuracyPctSafe(),
                walkForwardScore = wfScore,
                parameterCount = net.totalParameterCount(),
                sha256Hex = shaHex,
                isActive = isActive
            ),
            network = net,
            recoveredFromBackup = false
        )
    }

    fun saveAtomic(
        modelsDir: File,
        net: SpikePilotNeuralNet,
        modelId: String,
        modelName: String,
        symbol: String,
        createdAtMs: Long,
        walkForwardScore: Double,
        isActive: Boolean
    ): SpmModelMetadata {
        modelsDir.mkdirs()
        val target = File(modelsDir, "$modelId.spm")
        val tmp = File(modelsDir, "$modelId.spm.tmp")
        val bak = File(modelsDir, "$modelId.spm.bak")
        val nowMs = System.currentTimeMillis()

        val (bytes, shaHex) = serializeToBytes(
            net = net,
            modelId = modelId,
            modelName = modelName,
            symbol = symbol,
            createdAtMs = createdAtMs,
            updatedAtMs = nowMs,
            walkForwardScore = walkForwardScore
        )

        tmp.writeBytes(bytes)
        if (target.exists()) {
            // Preserve valid previous version as backup
            runCatching {
                deserializeFromBytes(target.readBytes(), target.absolutePath, isActive)
                target.copyTo(bak, overwrite = true)
            }
            target.delete()
        }
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }

        return SpmModelMetadata(
            modelId = modelId,
            modelName = modelName,
            symbol = symbol,
            createdAtMs = createdAtMs,
            updatedAtMs = nowMs,
            filePath = target.absolutePath,
            fileSizeBytes = bytes.size.toLong(),
            epoch = net.currentEpoch,
            adamStep = net.adamStep,
            learningRate = net.currentLr,
            trainLoss = net.lastTrainLoss,
            valLoss = net.lastValLoss,
            bestValLoss = net.bestValLoss,
            valAccuracyPct = net.lastValAccuracyPct,
            walkForwardScore = walkForwardScore,
            parameterCount = net.totalParameterCount(),
            sha256Hex = shaHex,
            isActive = isActive
        )
    }

    fun loadWithRecovery(modelFile: File, isActive: Boolean = false): LoadedSpmModel {
        val primaryAttempt = runCatching {
            deserializeFromBytes(modelFile.readBytes(), modelFile.absolutePath, isActive)
        }
        if (primaryAttempt.isSuccess) return primaryAttempt.getOrThrow()

        val bakFile = File("${modelFile.absolutePath}.bak")
        if (bakFile.exists()) {
            val backupLoaded = deserializeFromBytes(bakFile.readBytes(), modelFile.absolutePath, isActive)
            // Restore clean backup over corrupt primary
            bakFile.copyTo(modelFile, overwrite = true)
            return backupLoaded.copy(recoveredFromBackup = true)
        }
        throw primaryAttempt.exceptionOrNull() ?: IllegalStateException("Failed to load ${modelFile.name}")
    }

    private fun SpikePilotNeuralNet.valAccuracyPctSafe(): Double = lastValAccuracyPct

    private fun writeDoubleArray(dos: DataOutputStream, arr: DoubleArray) {
        dos.writeInt(arr.size)
        for (v in arr) dos.writeDouble(v)
    }

    private fun readDoubleArray(dis: DataInputStream): DoubleArray {
        val len = dis.readInt()
        val arr = DoubleArray(len)
        for (i in 0 until len) arr[i] = dis.readDouble()
        return arr
    }
}
