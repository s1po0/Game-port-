package com.s1po0.modly.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import com.s1po0.modly.AppState
import com.s1po0.modly.MainActivity
import com.s1po0.modly.ModlyPrefs
import com.s1po0.modly.R
import com.s1po0.modly.mesh.MeshData
import com.s1po0.modly.mesh.MeshGenerators
import com.s1po0.modly.mesh.MeshIO
import com.s1po0.modly.net.BlenderMcpClient
import com.s1po0.modly.net.HfSpaceApi
import com.s1po0.modly.net.ModlyApi
import com.s1po0.modly.util.ImageOps
import com.s1po0.modly.util.Storage
import com.s1po0.modly.viewer.ViewerActivity
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The Generate page, ported from the desktop flow:
 * pick photo → choose a downloaded backend model → (dynamic model params from
 * GET /model/params, remesh, texture) → POST /generate/from-image → poll
 * /generate/status → download the .glb → open in the 3D viewer.
 * The AI itself runs on the PC GPU (there is no CUDA/PyTorch desktop stack on
 * Android); the offline alternative here is an honest heightmap relief.
 */
class GenerateFragment : Fragment() {

    private val executor = Executors.newSingleThreadExecutor()
    private val cancelled = AtomicBoolean(false)
    @Volatile private var currentJobId: String? = null
    @Volatile private var generating = false

    private var pendingCameraFile: File? = null
    private var models: List<ModlyApi.BackendModel> = emptyList()
    private var modelIds: List<String> = listOf(FALLBACK_MODEL_ID)
    private var schema: List<ModlyApi.ParamSchema> = emptyList()
    private val paramGetters = LinkedHashMap<String, () -> Any?>()

    // Views (bound in onViewCreated)
    private lateinit var imagePreview: ImageView
    private lateinit var imageName: TextView
    private lateinit var engineSpinner: Spinner
    private lateinit var engineHint: TextView
    private lateinit var cloudModelSpinner: Spinner
    private lateinit var cloudModelSection: LinearLayout
    private lateinit var cloudModelHint: TextView
    private lateinit var qualitySpinner: Spinner
    private lateinit var modelSpinner: Spinner
    private lateinit var modelHint: TextView
    private lateinit var paramsContainer: LinearLayout
    private lateinit var textureSwitch: Switch
    private lateinit var textureResSpinner: Spinner
    private lateinit var collectionEdit: EditText
    private lateinit var promptEdit: EditText
    private lateinit var progressBar: ProgressBar
    private lateinit var statusText: TextView
    private lateinit var generateButton: Button
    private lateinit var cancelButton: Button
    private lateinit var remeshQuad: RadioButton
    private lateinit var remeshTriangle: RadioButton

    private lateinit var pickImageLauncher: ActivityResultLauncher<String>
    private lateinit var cameraLauncher: ActivityResultLauncher<Uri>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Register in onCreate (after attach, before STARTED). Registering at
        // construction time leaves the launcher unregistered in the
        // ActivityResultRegistry, so launch() throws "unregistered".
        pickImageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null && isAdded) importImageUri(uri)
        }
        cameraLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
            if (ok && isAdded) {
                pendingCameraFile?.let { f ->
                    if (f.exists() && f.length() > 0) setSelectedImage(f) else toastShort("Camera photo was empty")
                }
            }
            pendingCameraFile = null
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_generate, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        val prefs = ModlyPrefs(ctx)

        imagePreview = view.findViewById(R.id.gen_image_preview)
        imageName = view.findViewById(R.id.gen_image_name)
        engineSpinner = view.findViewById(R.id.gen_engine_spinner)
        engineHint = view.findViewById(R.id.gen_engine_hint)
        cloudModelSpinner = view.findViewById(R.id.gen_cloud_model_spinner)
        cloudModelSection = view.findViewById(R.id.gen_cloud_model_section)
        cloudModelHint = view.findViewById(R.id.gen_cloud_model_hint)
        qualitySpinner = view.findViewById(R.id.gen_quality_spinner)
        modelSpinner = view.findViewById(R.id.gen_model_spinner)
        modelHint = view.findViewById(R.id.gen_model_hint)
        paramsContainer = view.findViewById(R.id.gen_params_container)
        textureSwitch = view.findViewById(R.id.gen_texture_switch)
        textureResSpinner = view.findViewById(R.id.gen_texture_res_spinner)
        collectionEdit = view.findViewById(R.id.gen_collection_edit)
        promptEdit = view.findViewById(R.id.gen_prompt_edit)
        progressBar = view.findViewById(R.id.gen_progress)
        statusText = view.findViewById(R.id.gen_status_text)
        generateButton = view.findViewById(R.id.gen_btn_generate)
        cancelButton = view.findViewById(R.id.gen_btn_cancel)
        remeshQuad = view.findViewById(R.id.gen_remesh_quad)
        remeshTriangle = view.findViewById(R.id.gen_remesh_triangle)
        val remeshNone = view.findViewById<RadioButton>(R.id.gen_remesh_none)

        collectionEdit.setText(prefs.defaultCollection)
        when (prefs.lastRemesh) {
            "triangle" -> remeshTriangle.isChecked = true
            "none" -> remeshNone.isChecked = true
            else -> remeshQuad.isChecked = true
        }
        textureResSpinner.adapter = ArrayAdapter(
            ctx, android.R.layout.simple_spinner_dropdown_item, listOf("512", "1024", "2048"),
        )
        textureResSpinner.setSelection(1)

        engineSpinner.adapter = ArrayAdapter(
            ctx,
            android.R.layout.simple_spinner_dropdown_item,
            listOf(
                "Cloud — Hugging Face AI · FREE · works on this phone (default)",
                "PC backend — your computer GPU · FREE (needs PC)",
                "On-device relief — offline · FREE (no AI)",
                "Procedural 3D — offline from photo · FREE, unlimited (colored)",
                "Blender on phone (MCP) — offline, smooth detailed 3D · FREE",
            ),
        )
        val initialEngine = when (prefs.engine) {
            "pc", "relief", "cloud", "procedural", "blender" -> prefs.engine
            else -> "cloud"
        }
        engineSpinner.setSelection(ENGINE_VALUES.indexOf(initialEngine).coerceAtLeast(0))
        updateEngineHint(initialEngine)
        engineSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val value = ENGINE_VALUES.getOrNull(pos) ?: "cloud"
                prefs.engine = value
                updateEngineHint(value)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        // Cloud model picker, right here on the Generate page so it is
        // obvious which AI model will run (also changeable in Settings).
        // Selection is saved to prefs immediately.
        cloudModelSpinner.adapter = ArrayAdapter(
            ctx,
            android.R.layout.simple_spinner_dropdown_item,
            CLOUD_MODEL_LABELS,
        )
        cloudModelSpinner.setSelection(cloudModelPosition(prefs.cloudModel))
        updateCloudModelHint(prefs)
        cloudModelSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val value = CLOUD_MODEL_VALUES.getOrNull(pos) ?: "trellis2"
                prefs.cloudModel = value
                updateCloudModelHint(prefs)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        qualitySpinner.adapter = ArrayAdapter(
            ctx,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("High — most detailed (recommended)", "Normal — faster"),
        )
        qualitySpinner.setSelection(if (prefs.qualityMode == "normal") 1 else 0)
        qualitySpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                prefs.qualityMode = if (pos == 0) "high" else "normal"
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        view.findViewById<View>(R.id.gen_btn_pick).setOnClickListener {
            try {
                pickImageLauncher.launch("image/*")
            } catch (e: Throwable) {
                requireContext().toast("Image picker failed: ${e.message}", long = true)
            }
        }
        view.findViewById<View>(R.id.gen_btn_camera).setOnClickListener { launchCamera() }
        view.findViewById<View>(R.id.gen_btn_studio).setOnClickListener {
            (activity as? MainActivity)?.showStudio()
        }
        generateButton.setOnClickListener { startGeneration() }
        cancelButton.setOnClickListener { cancelGeneration() }
        view.findViewById<View>(R.id.gen_btn_relief).setOnClickListener { startReliefDialog() }

        modelSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val modelId = modelIds.getOrNull(pos) ?: return
                prefs.lastModelId = modelId
                loadSchema(modelId)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        refreshImagePreview()
        loadModels()
    }

    override fun onResume() {
        super.onResume()
        refreshImagePreview()
        // Cloud model / token may have been changed in Settings while away.
        if (::cloudModelSpinner.isInitialized) {
            val prefs = ModlyPrefs(requireContext())
            val pos = cloudModelPosition(prefs.cloudModel)
            if (cloudModelSpinner.selectedItemPosition != pos) {
                cloudModelSpinner.setSelection(pos)
            }
            if (::qualitySpinner.isInitialized) {
                val qPos = if (prefs.qualityMode == "normal") 1 else 0
                if (qualitySpinner.selectedItemPosition != qPos) qualitySpinner.setSelection(qPos)
            }
            updateCloudModelHint(prefs)
            updateEngineHint(prefs.engine)
        }
        // Backend/models may have changed in Settings while we were away.
        loadModels()
    }

    override fun onDestroy() {
        cancelled.set(true)
        executor.shutdownNow()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ image

    private fun importImageUri(uri: Uri) {
        val ctx = requireContext()
        val name = Storage.queryDisplayName(ctx, uri)
        val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "photo.jpg" }
        val dest = File(Storage.imagesDir(ctx), "${kotlin.math.abs(safe.hashCode())}_$safe")
        executor.execute {
            try {
                Storage.copyUriToFile(ctx, uri, dest)
                runOnView { setSelectedImage(dest) }
            } catch (e: Throwable) {
                runOnView { toastShort("Could not read image: ${e.message}") }
            }
        }
    }

    private fun launchCamera() {
        val ctx = requireContext()
        val file = File(Storage.imagesDir(ctx), "camera_${System.currentTimeMillis()}.jpg")
        pendingCameraFile = file
        try {
            val uri = FileProvider.getUriForFile(ctx, "com.s1po0.modly.fileprovider", file)
            cameraLauncher.launch(uri)
        } catch (e: Throwable) {
            pendingCameraFile = null
            toastShort("Camera unavailable: ${e.message}")
        }
    }

    private fun setSelectedImage(file: File) {
        AppState.selectedImageFile = file
        refreshImagePreview()
    }

    private fun refreshImagePreview() {
        if (!::imagePreview.isInitialized) return
        val file = AppState.selectedImageFile
        if (file == null || !file.exists()) {
            imagePreview.setImageResource(R.drawable.ic_image)
            imageName.text = "No image selected"
            return
        }
        imageName.text = "${file.name} · ${Storage.formatBytes(file.length())}"
        // Downscaled preview only (never decode a 50 MP photo at full size).
        val bmp = try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) sample *= 2
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )
        } catch (_: Exception) {
            null
        }
        if (bmp != null) imagePreview.setImageBitmap(bmp)
    }

    // ------------------------------------------------------------------ models

    private fun loadModels() {
        if (!::modelSpinner.isInitialized) return
        val ctx = requireContext()
        val url = ModlyPrefs(ctx).backendUrl
        if (url.isBlank()) {
            modelIds = listOf(FALLBACK_MODEL_ID)
            setModelSpinner(listOf("SF3D — default (connect a backend to list real models)"))
            modelHint.text = "No backend configured. The AI models live on your PC — see Settings → How to connect."
            loadSchema(FALLBACK_MODEL_ID)
            return
        }
        modelHint.text = "Loading models from $url …"
        executor.execute {
            try {
                val api = ModlyApi(url)
                if (!api.health()) throw IllegalStateException("Backend at $url did not answer as Modly")
                val all = api.allModels()
                val downloaded = all.filter { it.downloaded }
                models = if (downloaded.isNotEmpty()) downloaded else all
                modelIds = models.map { it.id }
                runOnView {
                    if (models.isEmpty()) {
                        modelIds = listOf(FALLBACK_MODEL_ID)
                        setModelSpinner(listOf("No model downloaded on the PC yet"))
                        modelHint.text = "Install a model in desktop Modly (Models → Extensions), then refresh."
                    } else {
                        setModelSpinner(models.map { m ->
                            buildString {
                                append(m.name)
                                if (!m.downloaded) append(" (not downloaded)")
                                if (m.active) append(" · active")
                            }
                        })
                        val last = ModlyPrefs(ctx).lastModelId
                        val idx = modelIds.indexOf(last)
                        if (idx >= 0) modelSpinner.setSelection(idx)
                        modelHint.text = "${models.size} model(s) on the PC backend."
                        loadSchema(modelIds[modelSpinner.selectedItemPosition.coerceAtLeast(0)])
                    }
                }
            } catch (e: Throwable) {
                runOnView {
                    modelIds = listOf(FALLBACK_MODEL_ID)
                    setModelSpinner(listOf("SF3D — default (backend unreachable)"))
                    modelHint.text = "Backend unreachable: ${e.message}"
                }
            }
        }
    }

    private fun setModelSpinner(labels: List<String>) {
        val ctx = requireContext()
        modelSpinner.adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, labels)
    }

    /**
     * Render the backend's dynamic parameter schema (same contract as the
     * desktop GenerationOptions): select / float / int / bool / string.
     */
    private fun loadSchema(modelId: String) {
        val ctx = requireContext()
        val url = ModlyPrefs(ctx).backendUrl
        paramsContainer.removeAllViews()
        paramGetters.clear()
        schema = emptyList()
        if (url.isBlank()) return
        executor.execute {
            try {
                val params = ModlyApi(url).params(modelId)
                runOnView { buildParamViews(params) }
            } catch (_: Exception) {
                // Schema is optional: common fields (remesh/texture) still work.
            }
        }
    }

    private fun buildParamViews(params: List<ModlyApi.ParamSchema>) {
        schema = params
        paramsContainer.removeAllViews()
        paramGetters.clear()
        val ctx = requireContext()
        for (param in params) {
            val label = TextView(ctx).apply {
                text = param.label + if (param.tooltip.isNotBlank()) " — ${param.tooltip}" else ""
                textSize = 13f
                setTextColor(resources.getColor(R.color.modly_text, null))
                setPadding(0, 12, 0, 4)
            }
            paramsContainer.addView(label)
            when (param.type.lowercase()) {
                "select" -> {
                    val spinner = Spinner(ctx)
                    val labels = param.options.map { it.second }
                    spinner.adapter = ArrayAdapter(
                        ctx, android.R.layout.simple_spinner_dropdown_item, labels,
                    )
                    val defIndex = param.options.indexOfFirst { it.first.toString() == param.defaultValue?.toString() }
                    if (defIndex >= 0) spinner.setSelection(defIndex)
                    paramsContainer.addView(spinner)
                    paramGetters[param.id] = {
                        val pos = spinner.selectedItemPosition
                        param.options.getOrNull(pos)?.first ?: param.defaultValue
                    }
                }
                "bool", "boolean" -> {
                    val sw = Switch(ctx)
                    sw.isChecked = param.defaultValue as? Boolean ?: false
                    paramsContainer.addView(sw)
                    paramGetters[param.id] = { sw.isChecked }
                }
                "float", "double" -> {
                    val minV = param.min ?: 0.0
                    val maxV = param.max ?: 1.0
                    val stepV = param.step ?: 0.1
                    val steps = max(1, ((maxV - minV) / stepV).roundToInt())
                    val seek = SeekBar(ctx).apply { max = steps }
                    val def = (param.defaultValue as? Number)?.toDouble() ?: minV
                    seek.progress = (((def - minV) / stepV).roundToInt()).coerceIn(0, steps)
                    val valueText = TextView(ctx).apply { textSize = 12f }
                    fun fmt(): String {
                        val v = minV + seek.progress * stepV
                        return String.format("%.2f", v)
                    }
                    valueText.text = fmt()
                    seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { valueText.text = fmt() }
                        override fun onStartTrackingTouch(s: SeekBar?) {}
                        override fun onStopTrackingTouch(s: SeekBar?) {}
                    })
                    paramsContainer.addView(seek)
                    paramsContainer.addView(valueText)
                    paramGetters[param.id] = { minV + seek.progress * stepV }
                }
                "int", "integer" -> {
                    val minV = param.min
                    val maxV = param.max
                    if (minV != null && maxV != null && (maxV - minV) <= 500) {
                        val seek = SeekBar(ctx).apply { max = (maxV - minV).toInt() }
                        val def = (param.defaultValue as? Number)?.toInt() ?: minV.toInt()
                        seek.progress = (def - minV.toInt()).coerceIn(0, seek.max)
                        val valueText = TextView(ctx).apply { textSize = 12f; text = def.toString() }
                        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                                valueText.text = (minV.toInt() + p).toString()
                            }
                            override fun onStartTrackingTouch(s: SeekBar?) {}
                            override fun onStopTrackingTouch(s: SeekBar?) {}
                        })
                        paramsContainer.addView(seek)
                        paramsContainer.addView(valueText)
                        paramGetters[param.id] = { minV.toInt() + seek.progress }
                    } else {
                        val edit = EditText(ctx).apply {
                            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
                            setText(param.defaultValue?.toString() ?: "")
                            hint = if (param.id == "seed") "-1 = random" else ""
                        }
                        paramsContainer.addView(edit)
                        paramGetters[param.id] = { edit.text.toString().toIntOrNull() ?: param.defaultValue }
                    }
                }
                else -> {
                    val edit = EditText(ctx).apply {
                        setText(param.defaultValue?.toString() ?: "")
                    }
                    paramsContainer.addView(edit)
                    paramGetters[param.id] = { edit.text.toString() }
                }
            }
        }
    }

    private fun collectParams(): MutableMap<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for ((id, getter) in paramGetters) {
            try {
                out[id] = getter()
            } catch (_: Exception) {
            }
        }
        return out
    }

    // ------------------------------------------------------------------ generate

    private fun selectedRemesh(): String = when {
        remeshQuad.isChecked -> "quad"
        remeshTriangle.isChecked -> "triangle"
        else -> "none"
    }

    private fun setGeneratingUI(on: Boolean, status: String = "", progress: Int = -1) {
        runOnView {
            generating = on
            progressBar.visibility = if (on) View.VISIBLE else View.GONE
            if (progress >= 0) progressBar.progress = progress
            if (status.isNotBlank()) statusText.text = status
            generateButton.isEnabled = !on
            cancelButton.isEnabled = on
            cancelButton.visibility = if (on) View.VISIBLE else View.GONE
        }
    }

    private fun startGeneration() {
        val ctx = requireContext()
        val prefs = ModlyPrefs(ctx)
        val image = AppState.selectedImageFile
        if (image == null || !image.exists()) {
            toastShort("Pick an image first")
            return
        }
        when (engineValue()) {
            "relief" -> {
                startReliefDialog()
                return
            }
            "procedural" -> {
                startProceduralGeneration(image, prefs)
                return
            }
            "blender" -> {
                startBlenderGeneration(image, prefs)
                return
            }
            "cloud" -> {
                startCloudGeneration(image, prefs)
                return
            }
        }
        if (prefs.backendUrl.isBlank()) {
            AlertDialog.Builder(ctx)
                .setTitle("PC backend not connected")
                .setMessage(
                    "AI generation runs on your PC GPU with Modly's backend. " +
                        "Add your PC address in Settings, or use the offline On-device relief instead.\n\n" +
                        BackendHelp.HOW_TO_CONNECT,
                )
                .setPositiveButton("Open Settings") { _, _ ->
                    (activity as? MainActivity)?.showPage(MainActivity.PAGE_SETTINGS)
                }
                .setNegativeButton("On-device relief") { _, _ -> startReliefDialog() }
                .setNeutralButton("Cancel", null)
                .show()
            return
        }
        val modelId = modelIds.getOrNull(modelSpinner.selectedItemPosition)
            ?: modelIds.firstOrNull() ?: FALLBACK_MODEL_ID
        val collection = collectionEdit.text.toString().ifBlank { prefs.defaultCollection }
        val textureRes = textureResSpinner.selectedItem?.toString()?.toIntOrNull() ?: 1024
        val remesh = selectedRemesh()
        prefs.lastRemesh = remesh
        val params = collectParams()
        val prompt = promptEdit.text.toString().trim().ifBlank { null }
        if (prompt != null && !params.containsKey("prompt")) params["prompt"] = prompt

        cancelled.set(false)
        currentJobId = null
        setGeneratingUI(true, "Uploading ${image.name} to the PC backend…", 2)
        executor.execute {
            try {
                val api = ModlyApi(prefs.backendUrl)
                val uploadFile = Storage.uploadCopy(ctx, image)
                val jobId = api.generateFromImage(
                    imageFile = uploadFile,
                    modelId = modelId,
                    collection = collection,
                    remesh = remesh,
                    enableTexture = textureSwitch.isChecked,
                    textureResolution = textureRes,
                    paramsJson = ModlyApi.paramsToJson(params),
                    prompt = prompt,
                )
                currentJobId = jobId
                runOnView { setGeneratingUI(true, "Job $jobId queued on the PC…", 5) }

                var status: ModlyApi.JobStatus? = null
                while (!cancelled.get()) {
                    Thread.sleep(1500)
                    status = api.jobStatus(jobId)
                    val st = status
                    runOnView {
                        setGeneratingUI(
                            true,
                            (st.step ?: st.status) + " · ${st.progress}%",
                            st.progress,
                        )
                    }
                    if (st.status == "done" || st.status == "error" || st.status == "cancelled") break
                }
                val finalStatus = status
                if (cancelled.get()) {
                    api.cancelJob(jobId)
                    runOnView {
                        setGeneratingUI(false, "Cancelled")
                        toastShort("Generation cancelled")
                    }
                    return@execute
                }
                if (finalStatus == null) throw IllegalStateException("Lost contact with the job")
                if (finalStatus.status == "error") {
                    throw IllegalStateException(finalStatus.error ?: "Generation failed on the PC")
                }
                if (finalStatus.status != "done") {
                    throw IllegalStateException("Generation ended with status '${finalStatus.status}'")
                }
                val outputUrl = finalStatus.outputUrl
                    ?: throw IllegalStateException("Job done but no output_url returned")
                val ext = outputUrl.substringAfterLast('.', "glb")
                    .substringBefore('?').ifBlank { "glb" }
                val safeExt = if (ext.lowercase() in MeshIO.supportedExtensions) ext.lowercase() else "glb"
                val outFile = File(
                    File(Storage.meshesDir(ctx), collection.replace(Regex("[^A-Za-z0-9._-]"), "_")),
                    "${image.nameWithoutExtension}_${jobId.take(8)}.$safeExt",
                )
                runOnView { setGeneratingUI(true, "Downloading result…", 95) }
                api.downloadFile(outputUrl, outFile)
                // Save a small source thumbnail next to the mesh for the Library.
                try {
                    val bmp = Storage.loadBitmapDownscaled(image, maxDim = 512)
                    if (bmp != null) {
                        Storage.saveBitmap(
                            bmp,
                            File(Storage.imagesDir(ctx), outFile.nameWithoutExtension + ".jpg"),
                            android.graphics.Bitmap.CompressFormat.JPEG,
                        )
                        bmp.recycle()
                    }
                } catch (_: Exception) {
                }
                runOnView {
                    setGeneratingUI(false, "Done — opening in 3D viewer")
                    ctx.startActivity(ViewerActivity.intent(ctx, outFile))
                }
            } catch (e: Throwable) {
                if (!cancelled.get()) {
                    runOnView {
                        setGeneratingUI(false, "Failed: ${e.message}")
                        AlertDialog.Builder(ctx)
                            .setTitle("Generation failed")
                            .setMessage(
                                "${e.message}\n\nCheck that the PC backend is running " +
                                    "(uvicorn --host 0.0.0.0), the model is downloaded on the PC, " +
                                    "and both devices share Wi-Fi.",
                            )
                            .setPositiveButton("Open Settings") { _, _ ->
                                (activity as? MainActivity)?.showPage(MainActivity.PAGE_SETTINGS)
                            }
                            .setNegativeButton("Close", null)
                            .show()
                    }
                }
            }
        }
    }

    private fun cancelGeneration() {
        cancelled.set(true)
        val jobId = currentJobId
        val ctx = requireContext()
        val url = ModlyPrefs(ctx).backendUrl
        if (jobId != null && url.isNotBlank()) {
            executor.execute { try { ModlyApi(url).cancelJob(jobId) } catch (_: Exception) {} }
        }
        setGeneratingUI(false, "Cancelling…")
    }


    private fun engineValue(): String =
        ENGINE_VALUES.getOrNull(if (::engineSpinner.isInitialized) engineSpinner.selectedItemPosition else 0) ?: "cloud"

    private fun updateEngineHint(engine: String) {
        if (!::engineHint.isInitialized) return
        // The cloud model picker only belongs to the Cloud engine.
        if (::cloudModelSection.isInitialized) {
            cloudModelSection.visibility = if (engine == "cloud") View.VISIBLE else View.GONE
        }
        engineHint.text = when (engine) {
            "cloud" -> "DEFAULT · FREE · pick a photo, choose a cloud model BELOW, then press Generate (internet needed)."
            "relief" -> "FREE · fully offline on this phone: photo brightness becomes a 3D plate. Fast, but not AI — best for printing reliefs."
            "procedural" -> "OFFLINE · unlimited: builds a colored 3D model in code from your photo (silhouette + photo texture). No internet, no server."
            "blender" -> "ON THIS PHONE · Blender smooths + subdivides the model via MCP, then it opens here. \u26a0 Clears the current Blender scene. One-time free Blender app install needed."
            else -> "FREE, unlimited on your own hardware: runs on your PC with desktop Modly. Needs the PC backend address in Settings. Model/Remesh options below apply."
        }
    }

    private fun cloudModelPosition(model: String): Int =
        CLOUD_MODEL_VALUES.indexOf(model).coerceAtLeast(0)

    private fun cloudModelDisplayName(model: String): String = when (model) {
        "trellis2" -> "TRELLIS.2"
        "trellis1" -> "TRELLIS"
        "triposg" -> "TripoSG"
        "sf3d" -> "SF3D"
        "hunyuan21" -> "Hunyuan3D 2.1"
        else -> "TRELLIS.2"
    }

    private fun updateCloudModelHint(prefs: ModlyPrefs) {
        if (!::cloudModelHint.isInitialized) return
        // No API/token anywhere in the app: generation is always anonymous.
        cloudModelHint.text = when (prefs.cloudModel) {
            "trellis2" -> "TRELLIS.2 — strongest. Falls back to free TRELLIS, then SF3D, if busy."
            "triposg" -> "TripoSG — detailed shape + texture. Falls back to TRELLIS, then SF3D, if busy."
            "sf3d" -> "SF3D — colored, fastest, less detail."
            "hunyuan21" -> "Hunyuan3D — most detailed shape, no color."
            else -> "TRELLIS — most detailed free + colored. Recommended."
        }
    }

    private fun startCloudGeneration(image: File, prefs: ModlyPrefs) {
        val token = "" // API/token removed from the app entirely: always anonymous
        val model = prefs.cloudModel
        // Always anonymous (no API/token anywhere). Each model first tries
        // its own Space; doCloudGeneration falls through to the next free
        // model automatically when a free limit is hit.
        doCloudGeneration(
            image, prefs,
            token = token,
            // Only Hunyuan has a separate textured/geometry step.
            textured = model == "hunyuan21" && token.isNotBlank() && textureSwitch.isChecked,
            modelOverride = model,
        )
    }

    private fun doCloudGeneration(image: File, prefs: ModlyPrefs, token: String, textured: Boolean, modelOverride: String? = null) {
        val ctx = requireContext()
        cancelled.set(false)
        currentJobId = null
        val model = modelOverride ?: prefs.cloudModel
        setGeneratingUI(true, "Cloud AI (${cloudModelDisplayName(model)}): وێنەکەت ئامادە دەکرێت…", 3)
        executor.execute {
            try {
                val uploadFile = Storage.uploadCopy(ctx, image)
                val base = "cloud_hunyuan_${System.currentTimeMillis()}"
                val outDir = File(Storage.meshesDir(ctx), "cloud").apply { mkdirs() }
                val dest = File(outDir, "$base.glb")
                val whiteDest = File(outDir, "${base}_white.glb")
                val settings = HfSpaceApi.CloudSettings(
                    textured = textured,
                    steps = if (prefs.qualityMode == "normal") 30 else 50,
                    guidanceScale = 5.0,
                    seed = (0..999999).random().toDouble(),
                    octreeResolution = if (prefs.qualityMode == "normal") 320 else 384,
                    removeBackground = true,
                    numChunks = 8000,
                    randomizeSeed = true,
                )
                // Each model first tries its own Space. If its free limit
                // is hit, fall through to the next candidate automatically:
                // TRELLIS.2/TripoSG -> TRELLIS (free) -> SF3D (colored).
                val candidates: List<Pair<String, HfSpaceApi.CloudModel>> = when (model) {
                    "trellis2" -> listOf(
                        prefs.trellisSpaceUrl to HfSpaceApi.CloudModel.TRELLIS2,
                        prefs.trellis1SpaceUrl to HfSpaceApi.CloudModel.TRELLIS1,
                        prefs.sf3dSpaceUrl to HfSpaceApi.CloudModel.SF3D,
                    )
                    "triposg" -> listOf(
                        prefs.triposgSpaceUrl to HfSpaceApi.CloudModel.TRIPOSG,
                        prefs.trellis1SpaceUrl to HfSpaceApi.CloudModel.TRELLIS1,
                        prefs.sf3dSpaceUrl to HfSpaceApi.CloudModel.SF3D,
                    )
                    "sf3d" -> listOf(prefs.sf3dSpaceUrl to HfSpaceApi.CloudModel.SF3D)
                    "hunyuan21" -> listOf(
                        prefs.hfSpaceUrl to HfSpaceApi.CloudModel.HUNYUAN21,
                        prefs.trellis1SpaceUrl to HfSpaceApi.CloudModel.TRELLIS1,
                        prefs.sf3dSpaceUrl to HfSpaceApi.CloudModel.SF3D,
                    )
                    else -> listOf(
                        prefs.trellis1SpaceUrl to HfSpaceApi.CloudModel.TRELLIS1,
                        prefs.sf3dSpaceUrl to HfSpaceApi.CloudModel.SF3D,
                    )
                }
                var generated = false
                for ((index, candidate) in candidates.withIndex()) {
                    if (cancelled.get()) throw HfSpaceApi.CancelledByUser()
                    try {
                        HfSpaceApi(candidate.first, null, candidate.second).generate(
                            image = uploadFile,
                            settings = settings,
                            isCancelled = { cancelled.get() },
                            onProgress = { text, pct ->
                                runOnView { setGeneratingUI(true, text, pct) }
                            },
                            destGlb = dest,
                            destWhiteGlb = whiteDest,
                        )
                        generated = true
                        break
                    } catch (e: HfSpaceApi.CloudException) {
                        if (index == candidates.lastIndex || cancelled.get()) throw e
                        runOnView {
                            setGeneratingUI(true, "${candidate.second} free limit — trying next model...", 20)
                        }
                    }
                }
                if (!generated) throw HfSpaceApi.CloudException("Generation failed.", HfSpaceApi.CloudException.Kind.SERVER)
                // Source thumbnail for the Library, same as PC generations.
                try {
                    val bmp = Storage.loadBitmapDownscaled(image, maxDim = 512)
                    if (bmp != null) {
                        Storage.saveBitmap(
                            bmp,
                            File(Storage.imagesDir(ctx), dest.nameWithoutExtension + ".jpg"),
                            android.graphics.Bitmap.CompressFormat.JPEG,
                        )
                        bmp.recycle()
                    }
                } catch (_: Throwable) {
                }
                runOnView {
                    setGeneratingUI(false, "تەواو بوو! — Done, opening in 3D viewer")
                    ctx.startActivity(ViewerActivity.intent(ctx, dest))
                }
            } catch (e: HfSpaceApi.CancelledByUser) {
                runOnView {
                    setGeneratingUI(false, "Cancelled")
                    toastShort("Cloud generation cancelled")
                }
            } catch (e: HfSpaceApi.CloudException) {
                if (!cancelled.get()) {
                    runOnView {
                        setGeneratingUI(false, "Cloud failed: ${e.message}")
                        val explanation = when (e.kind) {
                            HfSpaceApi.CloudException.Kind.QUOTA ->
                                "سنووری GPUـی خۆڕایی ئەمڕۆ تەواو بووە و لەگەڵ هەموو بەکارهێنەران هاوبەشە. دواتر هەوڵبدەرەوە."
                            HfSpaceApi.CloudException.Kind.AUTH ->
                                "سێرڤەرەکە داواکارییەکەی ڕەتکردەوە. دواتر هەوڵبدەرەوە."
                            HfSpaceApi.CloudException.Kind.NETWORK ->
                                "کێشەی ئینتەرنێت هەیە. ئینتەرنێتەکەت بپشکنە و دووبارە هەوڵبدە.\n\n"
                            else -> ""
                        }
                        val cleanMessage = (e.message ?: "Unknown error")
                            .substringBefore("Authenticate with a Hugging Face token")
                            .trim()
                        AlertDialog.Builder(ctx)
                            .setTitle("هەڵە ڕوویدا — Cloud generation failed")
                            .setMessage(explanation + cleanMessage)
                            .setPositiveButton("SF3D بە ڕەنگەوە — بێ سنوور") { _, _ ->
                                val p2 = ModlyPrefs(ctx)
                                p2.cloudModel = "sf3d"
                                if (::cloudModelSpinner.isInitialized) {
                                    cloudModelSpinner.setSelection(cloudModelPosition("sf3d"))
                                }
                                doCloudGeneration(image, p2, token = "", textured = false, modelOverride = "sf3d")
                            }
                            .setNegativeButton("On-device relief (offline)") { _, _ -> startReliefDialog() }
                            .setNeutralButton("Close", null)
                            .show()
                    }
                }
            } catch (e: Throwable) {
                if (!cancelled.get()) {
                    runOnView {
                        setGeneratingUI(false, "Cloud failed: ${e.message}")
                        toastShort("Cloud generation failed: ${e.message}")
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ relief

    // ------------------------------------------------------------- procedural

    private fun scaledToMax(bmp: Bitmap, maxDim: Int): Bitmap {
        val longest = maxOf(bmp.width, bmp.height)
        if (longest <= maxDim) return bmp
        val s = maxDim.toFloat() / longest.toFloat()
        return Bitmap.createScaledBitmap(
            bmp,
            (bmp.width * s).toInt().coerceAtLeast(2),
            (bmp.height * s).toInt().coerceAtLeast(2),
            true,
        )
    }

    /** Subject mask: alpha if the photo has one, else corner-colour flood fill. */
    private fun subjectMask(bmp: Bitmap): BooleanArray {
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        var transparent = 0
        for (c in px) if (((c ushr 24) and 255) < 128) transparent++
        if (transparent > px.size / 20) {
            return BooleanArray(px.size) { (((px[it] ushr 24) and 255) > 40) }
        }
        var sr = 0L; var sg = 0L; var sb = 0L; var sn = 0L
        fun addCorner(cx: Int, cy: Int) {
            for (dy in 0 until 4) for (dx in 0 until 4) {
                val x = cx + dx; val y = cy + dy
                if (x in 0 until w && y in 0 until h) {
                    val c = px[y * w + x]
                    sr += (c shr 16) and 255; sg += (c shr 8) and 255; sb += c and 255; sn++
                }
            }
        }
        addCorner(0, 0); addCorner(w - 4, 0); addCorner(0, h - 4); addCorner(w - 4, h - 4)
        val br = (sr / sn).toInt(); val bgc = (sg / sn).toInt(); val bb = (sb / sn).toInt()
        val bg = BooleanArray(px.size)
        val q = IntArray(px.size)
        var head = 0; var tail = 0
        fun visit(i: Int) {
            if (bg[i]) return
            val c = px[i]
            val dr = ((c shr 16) and 255) - br; val dg = ((c shr 8) and 255) - bgc; val db = (c and 255) - bb
            if (dr * dr + dg * dg + db * db < 48 * 48) { bg[i] = true; q[tail++] = i }
        }
        for (x in 0 until w) { visit(x); visit((h - 1) * w + x) }
        for (y in 0 until h) { visit(y * w); visit(y * w + w - 1) }
        while (head < tail) {
            val i = q[head++]; val x = i % w; val y = i / w
            if (x > 0) visit(i - 1)
            if (x < w - 1) visit(i + 1)
            if (y > 0) visit(i - w)
            if (y < h - 1) visit(i + w)
        }
        val mask = BooleanArray(px.size) { !bg[it] }
        val fg = mask.count { it }
        if (fg < px.size / 20 || fg > px.size * 98 / 100) return BooleanArray(px.size) { true }
        return mask
    }

    private fun startProceduralGeneration(image: File, prefs: ModlyPrefs) {
        val ctx = requireContext()
        cancelled.set(false)
        setGeneratingUI(true, "Procedural 3D: building from photo (offline)…", 20)
        executor.execute {
            try {
                val high = prefs.qualityMode != "normal"
                val src = Storage.loadBitmapDownscaled(image, 1024)
                    ?: throw IllegalStateException("Could not decode image")
                val grid = scaledToMax(src, if (high) 176 else 128)
                val mask = subjectMask(grid)
                val w = grid.width; val h = grid.height
                val argb = IntArray(w * h)
                grid.getPixels(argb, 0, w, 0, 0, w, h)
                val baseMesh = MeshGenerators.proceduralPhotoMesh(
                    argb, w, h, mask, 100f, if (high) 34f else 24f,
                )
                val texBmp = scaledToMax(src, 512)
                val bos = ByteArrayOutputStream()
                texBmp.compress(Bitmap.CompressFormat.PNG, 90, bos)
                val mesh = MeshData(
                    baseMesh.positions, baseMesh.indices,
                    baseMesh.colors, baseMesh.uvs, bos.toByteArray(),
                )
                val outDir = File(Storage.meshesDir(ctx), "cloud").apply { mkdirs() }
                val dest = File(outDir, "procedural_${System.currentTimeMillis()}.glb")
                dest.writeBytes(MeshIO.writeGlb(mesh))
                try {
                    val thumbBmp = Storage.loadBitmapDownscaled(image, maxDim = 512)
                    if (thumbBmp != null) {
                        Storage.saveBitmap(
                            thumbBmp,
                            File(Storage.imagesDir(ctx), dest.nameWithoutExtension + ".jpg"),
                            Bitmap.CompressFormat.JPEG,
                        )
                        thumbBmp.recycle()
                    }
                } catch (_: Throwable) {
                }
                if (grid !== src) grid.recycle()
                if (texBmp !== src && texBmp !== grid) texBmp.recycle()
                src.recycle()
                runOnView {
                    setGeneratingUI(false, "تەواو بوو! — Done, opening in 3D viewer")
                    ctx.startActivity(ViewerActivity.intent(ctx, dest))
                }
            } catch (e: Throwable) {
                if (!cancelled.get()) {
                    runOnView {
                        setGeneratingUI(false, "Procedural failed: ${e.message}")
                        toastShort("Procedural failed: ${e.message}")
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------- Blender MCP

    private fun startBlenderGeneration(image: File, prefs: ModlyPrefs) {
        val ctx = requireContext()
        if (!BlenderMcpClient.isBlenderInstalled(ctx)) {
            AlertDialog.Builder(ctx)
                .setTitle("Blender app not installed")
                .setMessage(
                    "This engine drives the free Blender app on THIS phone (MCP): " +
                        "Blender smooths and subdivides the model, then it opens right here.\n\n" +
                        "Press Download (about 251 MB, one time), install Blender, " +
                        "open it once, then come back and press Generate.",
                )
                .setPositiveButton("Download Blender") { _, _ ->
                    try {
                        startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse(BlenderMcpClient.APK_DOWNLOAD_URL),
                            ),
                        )
                    } catch (_: Throwable) {
                        toastShort("Could not open download page")
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }
        cancelled.set(false)
        setGeneratingUI(true, "Blender: building mesh from photo (offline)…", 15)
        executor.execute {
            var session: BlenderMcpClient.Session? = null
            try {
                val high = prefs.qualityMode != "normal"
                val src = Storage.loadBitmapDownscaled(image, 1024)
                    ?: throw IllegalStateException("Could not decode image")
                val grid = scaledToMax(src, if (high) 144 else 112)
                val mask = subjectMask(grid)
                val w = grid.width; val h = grid.height
                val argb = IntArray(w * h)
                grid.getPixels(argb, 0, w, 0, 0, w, h)
                val baseMesh = MeshGenerators.proceduralPhotoMesh(
                    argb, w, h, mask, 100f, if (high) 34f else 24f,
                )
                if (grid !== src) grid.recycle()
                src.recycle()
                if (cancelled.get()) return@execute

                val payload = BlenderMcpClient.encodeMeshPayload(baseMesh)
                runOnView {
                    setGeneratingUI(true, "Blender: opening Blender on this phone…", 30)
                }
                BlenderMcpClient.launchBlender(ctx)
                session = BlenderMcpClient.waitReady(120_000) { sec ->
                    if (!cancelled.get()) {
                        runOnView {
                            setGeneratingUI(
                                true,
                                "Blender: waiting for Blender MCP… ${sec}s (keep Blender open)",
                                35,
                            )
                        }
                    }
                }
                if (cancelled.get()) return@execute
                runOnView {
                    setGeneratingUI(true, "Blender: smoothing + detailing in Blender…", 55)
                }
                val script = BlenderMcpClient.enhanceScript(payload, subdivLevels = 1)
                val args = "{\"code\":\"" + ModlyApi.escapeJson(script) + "\"}"
                session.callTool("blender_execute", args)
                if (cancelled.get()) return@execute
                runOnView {
                    setGeneratingUI(true, "Blender: exporting GLB back to Modly…", 80)
                }
                val exprArgs = "{\"code\":\"" +
                    ModlyApi.escapeJson(BlenderMcpClient.downloadExpression()) +
                    "\",\"expression\":true}"
                val text = session.callTool("blender_execute", exprArgs)
                val b64 = BlenderMcpClient.extractBase64(text)
                val glb = java.util.Base64.getDecoder().decode(b64)
                if (glb.isEmpty()) throw IllegalStateException("Blender exported an empty file")
                val outDir = File(Storage.meshesDir(ctx), "cloud").apply { mkdirs() }
                val dest = File(outDir, "blender_${System.currentTimeMillis()}.glb")
                dest.writeBytes(glb)
                try {
                    val thumbBmp = Storage.loadBitmapDownscaled(image, maxDim = 512)
                    if (thumbBmp != null) {
                        Storage.saveBitmap(
                            thumbBmp,
                            File(Storage.imagesDir(ctx), dest.nameWithoutExtension + ".jpg"),
                            Bitmap.CompressFormat.JPEG,
                        )
                        thumbBmp.recycle()
                    }
                } catch (_: Throwable) {
                }
                runOnView {
                    setGeneratingUI(false, "تەواو بوو! — Done, opening in 3D viewer")
                    ctx.startActivity(ViewerActivity.intent(ctx, dest))
                }
            } catch (e: Throwable) {
                if (!cancelled.get()) {
                    runOnView {
                        setGeneratingUI(false, "Blender failed: ${e.message}")
                        toastShort("Blender failed: ${e.message}")
                    }
                }
            } finally {
                session?.close()
            }
        }
    }

    private fun startReliefDialog() {
        val ctx = requireContext()
        val image = AppState.selectedImageFile
        if (image == null || !image.exists()) {
            toastShort("Pick an image first")
            return
        }
        val depthEdit = EditText(ctx).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText("12")
            hint = "Depth in mm (default 12)"
        }
        val invertBox = CheckBox(ctx).apply { text = "Invert (bright = low)" }
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 16, 48, 8)
            addView(TextView(ctx).apply { text = "On-device relief (offline, not AI)\nHeight follows photo brightness. Width becomes 100 mm." })
            addView(depthEdit)
            addView(invertBox)
        }
        AlertDialog.Builder(ctx)
            .setTitle("Image → relief mesh")
            .setView(box)
            .setPositiveButton("Create relief") { _, _ ->
                val depth = depthEdit.text.toString().toFloatOrNull()?.coerceIn(1f, 60f) ?: 12f
                createRelief(image, depth, invertBox.isChecked)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun createRelief(image: File, depthMm: Float, invert: Boolean) {
        val ctx = requireContext()
        toastShort("Building relief mesh…")
        setGeneratingUI(true, "Building on-device relief…", 30)
        executor.execute {
            try {
                val bmp = Storage.loadBitmapDownscaled(image, maxDim = 1024)
                    ?: throw IllegalStateException("Could not decode image")
                val (lum, size) = ImageOps.luminanceGrid(bmp, maxDim = 110)
                bmp.recycle()
                val mesh = MeshGenerators.heightmapRelief(
                    luminance = lum,
                    width = size.first,
                    height = size.second,
                    widthMm = 100f,
                    depthMm = depthMm,
                    invert = invert,
                )
                val base = "relief_${image.nameWithoutExtension}_${System.currentTimeMillis()}"
                val glb = File(Storage.meshesDir(ctx), "$base.glb")
                glb.writeBytes(MeshIO.writeGlb(mesh))
                val stl = File(Storage.meshesDir(ctx), "$base.stl")
                stl.writeBytes(MeshIO.writeStl(mesh))
                runOnView {
                    setGeneratingUI(false, "Relief ready: $base.glb (+ .stl for printing)")
                    ctx.startActivity(ViewerActivity.intent(ctx, glb))
                }
            } catch (e: Throwable) {
                runOnView {
                    setGeneratingUI(false, "Relief failed: ${e.message}")
                    toastShort("Relief failed: ${e.message}")
                }
            }
        }
    }

    private fun toastShort(msg: String) {
        requireContext().toast(msg, long = msg.length > 60)
    }

    companion object {
        /** Upstream backend default (api/routers/generation.py model_id default). */
        private const val FALLBACK_MODEL_ID = "sf3d"
        private val ENGINE_VALUES = listOf("cloud", "pc", "relief", "procedural", "blender")
        private val CLOUD_MODEL_VALUES = listOf("trellis2", "trellis1", "triposg", "sf3d", "hunyuan21")
        private val CLOUD_MODEL_LABELS = listOf(
            "TRELLIS.2 — strongest detail + color",
            "TRELLIS — most detailed free (no setup needed)",
            "TripoSG — very detailed shape + texture",
            "SF3D — colored, fast (less detail)",
            "Hunyuan3D 2.1 — most detailed shape, no color",
        )
    }
}
