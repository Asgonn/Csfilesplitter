package com.example.utils

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import java.io.*
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class LocalSplitResult(
    val fileName: String,
    val fileSize: Long,
    val localPath: String,
    val lineCount: Int
)

object FileSplitter {
    private const val TAG = "FileSplitter"

    /**
     * Gets file name and size from a Uri
     */
    fun getFileInfo(context: Context, uri: Uri): Pair<String, Long> {
        var name = "unknown.cs"
        var size = 0L
        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIndex != -1) {
                        name = cursor.getString(nameIndex)
                    }
                    if (sizeIndex != -1) {
                        size = cursor.getLong(sizeIndex)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error resolving user file info", e)
        }
        
        // Fallback for file uris
        if (size == 0L && uri.scheme == "file") {
            uri.path?.let { path ->
                val f = File(path)
                if (f.exists()) {
                    name = f.name
                    size = f.length()
                }
            }
        }
        return Pair(name, size)
    }

    /**
     * Generates a large C# (.cs) sample file containing valid C# structure to test the app.
     * This is useful both in live testing and for demonstration models.
     */
    fun generateLargeSampleCsFile(context: Context, targetSizeMb: Int): File {
        val sampleDir = File(context.cacheDir, "samples")
        if (!sampleDir.exists()) sampleDir.mkdirs()
        
        val sampleFile = File(sampleDir, "large_sample_${targetSizeMb}mb.cs")
        if (sampleFile.exists()) {
            // If already generated and size matches, re-use
            val expectedSize = targetSizeMb * 1024L * 1024L
            if (Math.abs(sampleFile.length() - expectedSize) < 100 * 1024) {
                return sampleFile
            }
            sampleFile.delete()
        }

        val namespaces = listOf("System", "System.Collections.Generic", "System.Linq", "System.Threading.Tasks")
        val classes = listOf("UserManager", "PaymentProcessor", "DataPipeline", "LoggerService", "NotificationHub", "QueryOptimizer")
        val verbs = listOf("Process", "Validate", "Synchronize", "Analyze", "Optimize", "Broadcast", "Audit")
        val fields = listOf("Transaction", "Profile", "Metrics", "Database", "Payload", "Telemetry", "Config")

        BufferedWriter(FileWriter(sampleFile)).use { writer ->
            // Write standard header
            writer.write("// ==================================================================\n")
            writer.write("// AUTOMATICALLY GENERATED DEEP-NESTED LARGE C# CODE SAMPLE\n")
            writer.write("// Generated on: ${System.currentTimeMillis()}\n")
            writer.write("// Used for performance partitioning & split testing\n")
            writer.write("// Size target: $targetSizeMb MB\n")
            writer.write("// ==================================================================\n\n")

            for (ns in namespaces) {
                writer.write("using $ns;\n")
            }
            writer.write("\nnamespace CSFileSplitter.SampleHub\n{\n")

            var currentBytes = 0L
            val targetBytes = targetSizeMb * 1024L * 1024L
            var blockIndex = 1

            while (currentBytes < targetBytes) {
                val className = classes[blockIndex % classes.size] + blockIndex
                
                val classBlock = StringBuilder()
                classBlock.append("    /// <summary>\n")
                classBlock.append("    /// High throughput processor class segment #$blockIndex\n")
                classBlock.append("    /// </summary>\n")
                classBlock.append("    public class $className\n")
                classBlock.append("    {\n")
                classBlock.append("        private readonly list<string> _history = new List<string>();\n")
                classBlock.append("        private readonly object _lock = new object();\n")
                classBlock.append("        public string ProcessSegmentKey { get; set; } = \"SEG_$blockIndex\";\n")
                classBlock.append("        public int ActiveWorkers { get; set; } = ${blockIndex % 16 + 1};\n\n")

                // Generate sub methods to puff out size
                for (m in 1..4) {
                    val verb = verbs[(m + blockIndex) % verbs.size]
                    val field = fields[(m * blockIndex) % fields.size]
                    classBlock.append("        public async Task<bool> ${verb}${field}Async(string identifier, double rateLimit)\n")
                    classBlock.append("        {\n")
                    classBlock.append("            if (string.IsNullOrEmpty(identifier))\n")
                    classBlock.append("                throw new ArgumentNullException(nameof(identifier));\n\n")
                    classBlock.append("            Logger.LogInformation($\"Starting ${verb}${field} operations for segment {ProcessSegmentKey}...\");\n")
                    classBlock.append("            var stateValue = 0.0;\n")
                    classBlock.append("            for (int i = 0; i < 150; i++)\n")
                    classBlock.append("            {\n")
                    classBlock.append("                stateValue += Math.Sqrt(i) * rateLimit;\n")
                    classBlock.append("                if (i % 20 == 0)\n")
                    classBlock.append("                {\n")
                    classBlock.append("                    lock (_lock)\n")
                    classBlock.append("                    {\n")
                    classBlock.append("                        _history.Add($\"State check at step {i}: {stateValue:F4}\");\n")
                    classBlock.append("                    }\n")
                    classBlock.append("                }\n")
                    classBlock.append("            }\n")
                    classBlock.append("            await Task.Delay(2);\n")
                    classBlock.append("            return stateValue > 10.0;\n")
                    classBlock.append("        }\n\n")
                }

                classBlock.append("    }\n\n")

                val blockStr = classBlock.toString()
                writer.write(blockStr)
                currentBytes += blockStr.toByteArray(Charsets.UTF_8).size
                blockIndex++
            }

            writer.write("}\n")
        }

        return sampleFile
    }

    /**
     * Splits a .cs File by target maximum chunk byte size, ensuring we snap to line endings
     */
    fun splitByChunkSize(
        context: Context,
        sourceUri: Uri,
        targetChunkSizeBytes: Long,
        onProgress: (Float) -> Unit
    ): List<LocalSplitResult> {
        val (originalName, originalSize) = getFileInfo(context, sourceUri)
        val ext = if (originalName.contains(".")) originalName.substringAfterLast(".") else "cs"
        val rawName = if (originalName.contains(".")) originalName.substringBeforeLast(".") else originalName

        val runId = System.currentTimeMillis()
        val runDir = File(context.filesDir, "splits/run_$runId")
        if (!runDir.exists()) runDir.mkdirs()

        val results = mutableListOf<LocalSplitResult>()
        
        var inputStream = context.contentResolver.openInputStream(sourceUri) 
            ?: throw IOException("Cannot open input stream for source URI")

        var reader = BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8))
        
        try {
            var splitIndex = 1
            var currentBytesInChunk = 0L
            var currentChunkLineCount = 0
            
            var currentChunkFile: File? = null
            var currentWriter: BufferedWriter? = null

            fun startNewChunk(): BufferedWriter {
                val newFile = File(runDir, "${rawName}_part$splitIndex.$ext")
                currentChunkFile = newFile
                currentBytesInChunk = 0L
                currentChunkLineCount = 0
                return BufferedWriter(FileWriter(newFile, false))
            }

            currentWriter = startNewChunk()
            var line: String?
            var bytesReadTotal = 0L

            while (reader.readLine().also { line = it } != null) {
                val currentLine = line ?: ""
                val lineBytes = (currentLine + "\n").toByteArray(Charsets.UTF_8)
                val lineLength = lineBytes.size

                bytesReadTotal += lineLength

                // Check if adding this exceeds our target byte boundary (only if we already wrote something)
                if (currentBytesInChunk > 0 && currentBytesInChunk + lineLength > targetChunkSizeBytes) {
                    // Close current chunk
                    currentWriter?.flush()
                    currentWriter?.close()

                    currentChunkFile?.let { file ->
                        results.add(
                            LocalSplitResult(
                                fileName = file.name,
                                fileSize = file.length(),
                                localPath = file.absolutePath,
                                lineCount = currentChunkLineCount
                            )
                        )
                    }

                    splitIndex++
                    currentWriter = startNewChunk()
                }

                currentWriter?.write(currentLine)
                currentWriter?.write("\n")
                currentBytesInChunk += lineLength
                currentChunkLineCount++

                if (originalSize > 0) {
                    val progress = (bytesReadTotal.toFloat() / originalSize.toFloat()).coerceIn(0f, 1f)
                    onProgress(progress)
                }
            }

            // Close final chunk
            currentWriter?.flush()
            currentWriter?.close()

            currentChunkFile?.let { file ->
                results.add(
                    LocalSplitResult(
                        fileName = file.name,
                        fileSize = file.length(),
                        localPath = file.absolutePath,
                        lineCount = currentChunkLineCount
                    )
                )
            }

        } finally {
            reader.close()
            inputStream.close()
        }

        onProgress(1.0f)
        return results
    }

    /**
     * Splits a .cs File into a specific number of equal pieces, snapped to line endings.
     */
    fun splitByPartCount(
        context: Context,
        sourceUri: Uri,
        partsCount: Int,
        onProgress: (Float) -> Unit
    ): List<LocalSplitResult> {
        val (_, originalSize) = getFileInfo(context, sourceUri)
        
        // Estimate size per chunk
        val targetSizePerPart = if (originalSize > 0) {
            originalSize / partsCount
        } else {
            // Fallback for streaming file sizes
            1024L * 1024L * 2L // 2MB fallback
        }

        return splitByChunkSize(context, sourceUri, targetSizePerPart, onProgress)
    }

    /**
     * Zips a collection of local files together for unified sharing
     */
    fun zipFiles(context: Context, files: List<File>, zipFileName: String): File {
        val zipDir = File(context.cacheDir, "exports")
        if (!zipDir.exists()) zipDir.mkdirs()

        val zipFile = File(zipDir, zipFileName)
        if (zipFile.exists()) zipFile.delete()

        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
            val buffer = ByteArray(8192)
            for (file in files) {
                if (!file.exists()) continue
                BufferedInputStream(FileInputStream(file)).use { bis ->
                    zos.putNextEntry(ZipEntry(file.name))
                    var length: Int
                    while (bis.read(buffer).also { length = it } > 0) {
                        zos.write(buffer, 0, length)
                    }
                    zos.closeEntry()
                }
            }
        }
        return zipFile
    }

    /**
     * Preview utility to read first N lines of a split file
     */
    fun readFirstNLines(file: File, maxLines: Int = 100): String {
        if (!file.exists()) return "File not found."
        val builder = StringBuilder()
        var lineCount = 0
        try {
            BufferedReader(FileReader(file)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    builder.append(line).append("\n")
                    lineCount++
                    if (lineCount >= maxLines) {
                        builder.append("\n// ... [Excedeu 100 linhas, arquivo completo possui mais linhas]")
                        break
                    }
                }
            }
        } catch (e: Exception) {
            builder.append("Erro lendo arquivo: ${e.message}")
        }
        return builder.toString()
    }
}
