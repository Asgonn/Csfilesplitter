package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.dao.SplitHistoryWithFiles
import com.example.data.model.SplitFileItem
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.SplitViewModel
import com.example.ui.viewmodel.SplitMode
import com.example.utils.FileSplitter
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    contentWindowInsets = WindowInsets.safeDrawing
                ) { innerPadding ->
                    MainSplitScreen(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainSplitScreen(modifier: Modifier = Modifier) {
    val viewModel: SplitViewModel = viewModel()
    val context = LocalContext.current

    // Observe State Flow
    val selectedFileName by viewModel.selectedFileName.collectAsStateWithLifecycle()
    val selectedFileSize by viewModel.selectedFileSize.collectAsStateWithLifecycle()
    val selectedFileUri by viewModel.selectedFileUri.collectAsStateWithLifecycle()

    val splitMode by viewModel.splitMode.collectAsStateWithLifecycle()
    val targetChunkSizeMb by viewModel.targetChunkSizeMb.collectAsStateWithLifecycle()
    val targetPartsCount by viewModel.targetPartsCount.collectAsStateWithLifecycle()

    val isSplitting by viewModel.isSplitting.collectAsStateWithLifecycle()
    val splitProgress by viewModel.splitProgress.collectAsStateWithLifecycle()
    val lastGeneratedRunId by viewModel.lastGeneratedRunId.collectAsStateWithLifecycle()
    val operationStatus by viewModel.operationStatus.collectAsStateWithLifecycle()
    val errorState by viewModel.errorState.collectAsStateWithLifecycle()
    val isGeneratingSample by viewModel.isGeneratingSample.collectAsStateWithLifecycle()

    val allHistory by viewModel.allHistory.collectAsStateWithLifecycle()

    // Preview state
    var fileToPreview by remember { mutableStateOf<SplitFileItem?>(null) }
    
    // For SAF folder picker
    var filesToExportSAF by remember { mutableStateOf<List<SplitFileItem>>(emptyList()) }

    // Launchers
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
        onResult = { uri ->
            if (uri != null) {
                viewModel.selectFile(uri)
            }
        }
    )

    val directoryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
        onResult = { uri ->
            if (uri != null && filesToExportSAF.isNotEmpty()) {
                viewModel.exportToSAFDirectory(context, filesToExportSAF, uri) {
                    Toast.makeText(context, "Todas as partes foram gravadas no diretório!", Toast.LENGTH_LONG).show()
                    filesToExportSAF = emptyList()
                }
            }
        }
    )

    // Current focused active run (either the last created one, or selected from history)
    var activeRunIdToShow by remember { mutableStateOf<Long?>(null) }
    
    LaunchedEffect(lastGeneratedRunId) {
        if (lastGeneratedRunId != null) {
            activeRunIdToShow = lastGeneratedRunId
        }
    }

    val currentActiveRun = allHistory.find { it.history.id == activeRunIdToShow }

    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.background)
    ) {
        // App Header Row
        HeaderBar(onWipeAll = {
            viewModel.wipeAllHistory()
            activeRunIdToShow = null
            Toast.makeText(context, "Armazenamento limpo com sucesso!", Toast.LENGTH_SHORT).show()
        })

        // Main responsive scroll containers
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            
            // Selected File Panel
            item {
                FileSelectionCard(
                    fileName = selectedFileName,
                    fileSize = selectedFileSize,
                    isGenerating = isGeneratingSample,
                    onSelectClick = { filePickerLauncher.launch("*/*") },
                    onClearClick = { 
                        viewModel.clearSelectedFile() 
                        if (activeRunIdToShow == lastGeneratedRunId) activeRunIdToShow = null
                    },
                    onGenerateSample = { mb -> viewModel.createSampleAndSelect(mb) }
                )
            }

            // Options segment (only active if a file is actually selected)
            if (selectedFileUri != null) {
                item {
                    ConfigurationCard(
                        splitMode = splitMode,
                        targetSizeMb = targetChunkSizeMb,
                        targetParts = targetPartsCount,
                        onModeChange = { viewModel.setSplitMode(it) },
                        onSizeChange = { viewModel.setTargetChunkSize(it) },
                        onPartsChange = { viewModel.setTargetPartsCount(it) }
                    )
                }

                // Split process trigger and feedback panel
                item {
                    SplitActionPanel(
                        isSplitting = isSplitting,
                        progress = splitProgress,
                        error = errorState,
                        status = operationStatus,
                        onSplitClick = { viewModel.performSplit() },
                        onClearError = { viewModel.clearError() }
                    )
                }
            }

            // Results Section (If split task succeeds or user re-opens historic runs)
            currentActiveRun?.let { run ->
                item {
                    HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f), thickness = 1.dp)
                }
                
                item {
                    ResultsExpansionPanel(
                        runDetails = run,
                        onClosePanel = { activeRunIdToShow = null },
                        onPreviewFile = { fileToPreview = it },
                        onShareFile = { file -> shareIndividualFile(context, file) },
                        onZipExport = {
                            viewModel.getZippedArchive(run.files) { zipFile ->
                                if (zipFile != null) shareZipFile(context, zipFile)
                            }
                        },
                        onSAFExport = {
                            filesToExportSAF = run.files
                            directoryPickerLauncher.launch(null)
                        }
                    )
                }
            }

            // History Log Panel
            if (allHistory.isEmpty()) {
                item {
                    HistoryEmptyState()
                }
            } else {
                item {
                    Text(
                        text = "HISTÓRICO DE DIVISÕES",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                    )
                }

                items(allHistory, key = { it.history.id }) { historyWithFiles ->
                    HistoryItemCard(
                        item = historyWithFiles,
                        isActive = historyWithFiles.history.id == activeRunIdToShow,
                        onSelectHistory = {
                            activeRunIdToShow = historyWithFiles.history.id
                        },
                        onDeleteHistory = {
                            if (activeRunIdToShow == historyWithFiles.history.id) {
                                activeRunIdToShow = null
                            }
                            viewModel.deleteRun(historyWithFiles.history.id)
                        }
                    )
                }
            }
        }
    }

    // Monospace Code Preview Overlay Dialog
    fileToPreview?.let { splitFile ->
        CodePreviewOverlay(
            fileItem = splitFile,
            onDismiss = { fileToPreview = null }
        )
    }
}

@Composable
fun HeaderBar(onWipeAll: () -> Unit) {
    var showMenu by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "</>",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 14.sp
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = "CS FILE SPLITTER",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary,
                    letterSpacing = 1.sp
                )
                Text(
                    text = "Terminal Studio",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.secondary,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        Box {
            IconButton(
                onClick = { showMenu = !showMenu },
                modifier = Modifier.testTag("menu_button")
            ) {
                Icon(
                    Icons.Default.MoreVert,
                    contentDescription = "Menu Opções",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false },
                modifier = Modifier.background(MaterialTheme.colorScheme.surface)
            ) {
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Limpar Tudo",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Limpar Armazenamento", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        }
                    },
                    onClick = {
                        showMenu = false
                        onWipeAll()
                    }
                )
            }
        }
    }
}

@Composable
fun FileSelectionCard(
    fileName: String,
    fileSize: Long,
    isGenerating: Boolean,
    onSelectClick: () -> Unit,
    onClearClick: () -> Unit,
    onGenerateSample: (Int) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, Color(0xFF44474F).copy(alpha = 0.3f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "1. ARQUIVO ORIGINAL DE CÓDIGO",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            )
            Spacer(modifier = Modifier.height(12.dp))

            if (fileName.isEmpty()) {
                // Drag and drop simulator UI for select
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.background)
                        .clickable { onSelectClick() }
                        .padding(vertical = 24.dp, horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Abrir Arquivos",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Selecionar Arquivo .cs",
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Clique para abrir do seu celular",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                            textAlign = TextAlign.Center
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                
                // Generator Playground
                Text(
                    text = "Não tem arquivo grande? Gere uma amostra real:",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
                Spacer(modifier = Modifier.height(6.dp))
                
                if (isGenerating) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            "Gerando código C# falso na memória...",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onGenerateSample(5) },
                            modifier = Modifier.weight(1f).testTag("sample_5mb"),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f), contentColor = MaterialTheme.colorScheme.secondary),
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            Text("5 MB Test", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                        Button(
                            onClick = { onGenerateSample(14) },
                            modifier = Modifier.weight(1f).testTag("sample_14mb"),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f), contentColor = MaterialTheme.colorScheme.primary),
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            Text("14 MB Test", fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = { onGenerateSample(30) },
                            modifier = Modifier.weight(1f).testTag("sample_30mb"),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f), contentColor = MaterialTheme.colorScheme.secondary),
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            Text("30 MB Test", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            } else {
                // Selected state Card
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.05f))
                        .border(BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)), RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "cs",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = fileName,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "Tamanho: ${formatByteSize(fileSize)} ($fileSize bytes)",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                            )
                        )
                    }
                    IconButton(
                        onClick = onClearClick,
                        modifier = Modifier.testTag("clear_file_button")
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Limpar arquivo",
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ConfigurationCard(
    splitMode: SplitMode,
    targetSizeMb: String,
    targetParts: String,
    onModeChange: (SplitMode) -> Unit,
    onSizeChange: (String) -> Unit,
    onPartsChange: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, Color(0xFF44474F).copy(alpha = 0.3f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "2. CONFIGURAR CRITÉRIO DE DIVISÃO",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            )
            Spacer(modifier = Modifier.height(12.dp))

            // MODE PICKER PILLS
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .padding(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (splitMode == SplitMode.BY_SIZE) MaterialTheme.colorScheme.surface else Color.Transparent)
                        .clickable { onModeChange(SplitMode.BY_SIZE) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "Por tamanho máximo",
                        fontWeight = FontWeight.Bold,
                        color = if (splitMode == SplitMode.BY_SIZE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        fontSize = 12.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (splitMode == SplitMode.BY_PARTS) MaterialTheme.colorScheme.surface else Color.Transparent)
                        .clickable { onModeChange(SplitMode.BY_PARTS) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "Número de partes",
                        fontWeight = FontWeight.Bold,
                        color = if (splitMode == SplitMode.BY_PARTS) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (splitMode == SplitMode.BY_SIZE) {
                // INPUT BY SIZE
                OutlinedTextField(
                    value = targetSizeMb,
                    onValueChange = onSizeChange,
                    modifier = Modifier.fillMaxWidth().testTag("target_size_input"),
                    label = { Text("Tamanho limite de cada arquivo") },
                    trailingIcon = { Text("MB", modifier = Modifier.padding(end = 8.dp), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.background,
                        unfocusedContainerColor = MaterialTheme.colorScheme.background
                    )
                )

                Spacer(modifier = Modifier.height(10.dp))
                // Quick suggestions row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val quickSizes = listOf("1.0", "2.5", "3.5", "5.0")
                    quickSizes.forEach { size ->
                        AssistChip(
                            onClick = { onSizeChange(size) },
                            label = { Text("$size MB", fontSize = 11.sp, fontFamily = FontFamily.Monospace) },
                            colors = AssistChipDefaults.assistChipColors(containerColor = if (targetSizeMb == size) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else Color.Transparent)
                        )
                    }
                }
                Text(
                    text = "*As divisões ocorrem no fim das linhas mais próximas do tamanho limite, mantendo a integridade do código C#.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(top = 4.dp)
                )

            } else {
                // INPUT BY PARTS
                OutlinedTextField(
                    value = targetParts,
                    onValueChange = onPartsChange,
                    modifier = Modifier.fillMaxWidth().testTag("target_parts_input"),
                    label = { Text("Número exato de divisões") },
                    trailingIcon = { Text("arquivos", modifier = Modifier.padding(end = 8.dp)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.background,
                        unfocusedContainerColor = MaterialTheme.colorScheme.background
                    )
                )

                Spacer(modifier = Modifier.height(10.dp))
                // Quick suggestions row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val quickParts = listOf("2", "4", "6", "8")
                    quickParts.forEach { parts ->
                        AssistChip(
                            onClick = { onPartsChange(parts) },
                            label = { Text("$parts partes", fontSize = 11.sp, fontFamily = FontFamily.Monospace) },
                            colors = AssistChipDefaults.assistChipColors(containerColor = if (targetParts == parts) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else Color.Transparent)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SplitActionPanel(
    isSplitting: Boolean,
    progress: Float,
    error: String?,
    status: String?,
    onSplitClick: () -> Unit,
    onClearError: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Error overlay banner
            error?.let { err ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = "Erro", tint = MaterialTheme.colorScheme.error)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(err, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                        IconButton(onClick = onClearError, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Limpar Erro", tint = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = isSplitting,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "PROCESSANDO DIVISÃO...",
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "${(progress * 100).toInt()}%",
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = progress,
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Lendo buffer e fatiando .cs de forma segura...",
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }

            if (!isSplitting) {
                Button(
                    onClick = onSplitClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("split_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = RoundedCornerShape(28.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Iniciar divisão")
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "EXECUTAR DIVISÃO DE ARQUIVO",
                        fontWeight = FontWeight.Black,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 0.5.sp
                    )
                }
            }
        }
    }
}

@Composable
fun ResultsExpansionPanel(
    runDetails: SplitHistoryWithFiles,
    onClosePanel: () -> Unit,
    onPreviewFile: (SplitFileItem) -> Unit,
    onShareFile: (SplitFileItem) -> Unit,
    onZipExport: () -> Unit,
    onSAFExport: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "RESULTADO ATIVO DA DIVISÃO",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    )
                    Text(
                        text = runDetails.history.originalFileName,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                
                IconButton(onClick = onClosePanel) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Fechar resultado",
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // STATS ROW
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text("Tamanho Bruto", fontSize = 10.sp, color = MaterialTheme.colorScheme.secondary, fontFamily = FontFamily.Monospace)
                    Text(formatByteSize(runDetails.history.originalSize), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text("Partes Criadas", fontSize = 10.sp, color = MaterialTheme.colorScheme.secondary, fontFamily = FontFamily.Monospace)
                    Text("${runDetails.history.splitCount} arquivos", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text("Configurações", fontSize = 10.sp, color = MaterialTheme.colorScheme.secondary, fontFamily = FontFamily.Monospace)
                    Text(runDetails.history.splitValue, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // LIST OF CREATED TRUNKS
            Text(
                "ARQUIVOS GERADOS:",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
            )
            Spacer(modifier = Modifier.height(6.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                runDetails.files.forEachIndexed { index, file ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.background)
                            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)), RoundedCornerShape(6.dp))
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                file.fileName,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "Tam: ${formatByteSize(file.fileSize)}",
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                )
                                Text(
                                    "Linhas: ${file.lineCount}",
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            // PREVIEW BUTTON
                            IconButton(
                                onClick = { onPreviewFile(file) },
                                modifier = Modifier.size(36.dp).testTag("preview_${index}")
                            ) {
                                Icon(
                                    Icons.Default.Info,
                                    contentDescription = "Visualizar código",
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            // SHARE INDIVIDUAL BUTTON
                            IconButton(
                                onClick = { onShareFile(file) },
                                modifier = Modifier.size(36.dp).testTag("share_${index}")
                            ) {
                                Icon(
                                    Icons.Default.Share,
                                    contentDescription = "Compartilhar",
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // ACCUMULATED BULK ACTIONS
            Text(
                "AÇÕES EM MASSA:",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
            )
            Spacer(modifier = Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onZipExport,
                    modifier = Modifier.weight(1f).testTag("zip_share_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                    shape = RoundedCornerShape(24.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) {
                    Icon(Icons.Default.Share, contentDescription = "ZIP", modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("ZIP & Enviar", fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }

                Button(
                    onClick = onSAFExport,
                    modifier = Modifier.weight(1f).testTag("saf_save_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    shape = RoundedCornerShape(24.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) {
                    Icon(Icons.Default.Check, contentDescription = "Salvar", modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Salvar Pasta", fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

@Composable
fun HistoryEmptyState() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Default.Info,
            contentDescription = "Sem divisões",
            tint = MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f),
            modifier = Modifier.size(44.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "Nenhuma divisão no histórico",
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
            textAlign = TextAlign.Center
        )
        Text(
            text = "Os arquivos divididos aparecerão salvos aqui.",
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun HistoryItemCard(
    item: SplitHistoryWithFiles,
    isActive: Boolean,
    onSelectHistory: () -> Unit,
    onDeleteHistory: () -> Unit
) {
    val dateString = remember(item.history.timestamp) {
        val formatter = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
        formatter.format(Date(item.history.timestamp))
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelectHistory() },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.05f) else MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            1.dp, 
            if (isActive) MaterialTheme.colorScheme.primary else Color(0xFF44474F).copy(alpha = 0.3f)
        )
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = item.history.splitCount.toString(),
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.secondary,
                    fontSize = 14.sp
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.history.originalFileName,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Orig: ${formatByteSize(item.history.originalSize)}",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    )
                    Text(
                        text = dateString,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                    )
                }
            }
            
            IconButton(
                onClick = onDeleteHistory, 
                modifier = Modifier.size(36.dp).testTag("delete_history_${item.history.id}")
            ) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "Excluir histórico",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
                )
            }
        }
    }
}

@Composable
fun CodePreviewOverlay(
    fileItem: SplitFileItem,
    onDismiss: () -> Unit
) {
    val fileBytesContent = remember(fileItem.localPath) {
        val f = File(fileItem.localPath)
        FileSplitter.readFirstNLines(f, 100)
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, Color(0xFF44474F).copy(alpha = 0.5f)),
            shape = RoundedCornerShape(24.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Dialog header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = fileItem.fileName,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Visualizando primeiras 100 linhas",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Fechar")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f))

                // Scrollable text viewport
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(12.dp)
                ) {
                    val scrollState = rememberScrollState()
                    Text(
                        text = fileBytesContent,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState)
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f))

                // Footer
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    Button(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(6.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text("ENTENDIDO", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

// Utility formatting
fun formatByteSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt().coerceIn(0, 3)
    val sizeResult = bytes / Math.pow(1024.0, digitGroups.toDouble())
    return String.format(Locale.US, "%.2f %s", sizeResult, units[digitGroups])
}

// Share helpers relying on safe FileProvider authorities
fun shareIndividualFile(context: Context, fileItem: SplitFileItem) {
    try {
        val f = File(fileItem.localPath)
        if (!f.exists()) {
            Toast.makeText(context, "Erro: Arquivo físico não encontrado.", Toast.LENGTH_SHORT).show()
            return
        }
        val authority = "com.aistudio.cssplitter.qzvmkx.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, f)
        
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Compartilhar parte"))
    } catch (e: Exception) {
        Toast.makeText(context, "Erro ao compartilhar arquivo: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
    }
}

fun shareZipFile(context: Context, zipFile: File) {
    try {
        val authority = "com.aistudio.cssplitter.qzvmkx.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, zipFile)
        
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Compartilhar todas as partes (ZIP)"))
    } catch (e: Exception) {
        Toast.makeText(context, "Erro ao compartilhar ZIP: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
    }
}
