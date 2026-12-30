package com.app.filements

import android.content.Context
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.SurfaceView
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import com.app.filaments.R
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.LightManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.Skybox
import com.google.android.filament.SwapChain
import com.google.android.filament.Viewport
import com.google.android.filament.android.UiHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.ResourceLoader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tan
import com.google.android.filament.View as FilamentView

/**
 * One card = header (name, Interact chip, Labels, Close) + 3D preview.
 * The card is draggable and resizable. Owns its own SurfaceView, Filament View,
 * Scene, Camera and asset.
 */
class ModelContainer(
    context: Context,
    private val engine: Engine,
    private val assetLoader: AssetLoader,
    private val resourceLoader: ResourceLoader,
    private val displayName: String,
    private val assetPath: String,
    private val onClose: (ModelContainer) -> Unit
) : LinearLayout(context) {

    companion object {
        private const val FOV_Y = 45.0
        private const val NEAR = 0.05
        private const val FAR = 50.0
        // Model is normalised to a bounding-sphere radius of 0.5; 0.6 leaves a margin.
        private const val FIT_RADIUS = 0.6f
        private const val ROTATE_SPEED = 0.4f
        private const val MIN_ZOOM = 0.25f
        private const val MAX_ZOOM = 4f
    }

    private enum class Mode { NORMAL, INTERACTION }

    private val density = resources.displayMetrics.density
    private fun dp(value: Float) = value * density
    private val minSizePx = (120 * density).toInt()

    // ---------- Filament objects (one set per container) ----------
    private val scene: Scene = engine.createScene()

    private val filamentView: FilamentView = engine.createView().apply {
        scene = this@ModelContainer.scene
        isPostProcessingEnabled = false
    }

    private val cameraEntity = EntityManager.get().create()
    private val camera: Camera = engine.createCamera(cameraEntity)

    private val lightEntity = EntityManager.get().create()
    private val skybox: Skybox = Skybox.Builder()
        .color(0.79f, 0.80f, 0.80f, 1f) // light grey preview, matches the design
        .build(engine)

    private val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
    private var swapChain: SwapChain? = null

    // ---------- Model state ----------
    private var asset: FilamentAsset? = null
    private var rootInstance = 0
    private var modelCenter = FloatArray(3)
    private var baseScale = 1f
    private var userScale = 1f
    private var rotX = 0f
    private var rotY = 0f
    private val transform = FloatArray(16)

    // ---------- Camera / projection (for label projection) ----------
    private var viewW = 0
    private var viewH = 0
    private val viewMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val vecIn = FloatArray(4)
    private val vecOut = FloatArray(4)
    private val worldTmp = FloatArray(16)

    // ---------- Labels ----------
    private var labelTexts: List<String> = emptyList()
    private var labelInstances = IntArray(0)
    private var labelPoints = FloatArray(0) // screen x,y pairs; NaN = off screen

    // ---------- UI state ----------
    private var mode = Mode.NORMAL
    private var labelsVisible = false
    private var dirty = true
    private var lastRawX = 0f
    private var lastRawY = 0f

    // ---------- Views ----------
    private val header: View =
        LayoutInflater.from(context).inflate(R.layout.view_card_header, this, false)
    private val modelNameView: TextView = header.findViewById(R.id.modelName)
    private val interactButton: Button = header.findViewById(R.id.interactButton)
    private val labelButton: ImageButton = header.findViewById(R.id.labelButton)
    private val closeButton: ImageButton = header.findViewById(R.id.closeButton)

    private val previewFrame = FrameLayout(context)
    private val surfaceView = SurfaceView(context)
    private val overlay = LabelOverlayView(context)

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (mode == Mode.NORMAL) resizeBy(detector.scaleFactor)
                else zoomBy(detector.scaleFactor)
                return true
            }
        }
    )

    init {
        orientation = VERTICAL
        background = ContextCompat.getDrawable(context, R.drawable.bg_card)
        clipToOutline = true

        // Filament wiring
        filamentView.camera = camera
        scene.skybox = skybox
        LightManager.Builder(LightManager.Type.SUN)
            .color(1f, 1f, 1f)
            .intensity(100000f)
            .direction(0f, -1f, -1f)
            .castShadows(false) // shadows are expensive on low-end GPUs
            .build(engine, lightEntity)
        scene.addEntity(lightEntity)

        uiHelper.setRenderCallback(object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) {
                swapChain?.let { engine.destroySwapChain(it) }
                swapChain = engine.createSwapChain(surface, uiHelper.swapChainFlags)
                markDirty()
            }

            override fun onDetachedFromSurface() {
                swapChain?.let {
                    engine.destroySwapChain(it)
                    engine.flushAndWait()
                }
                swapChain = null
            }

            override fun onResized(width: Int, height: Int) {
                if (width <= 0 || height <= 0) return
                filamentView.viewport = Viewport(0, 0, width, height)
                updateCamera(width, height)
                markDirty()
            }
        })
        uiHelper.attachTo(surfaceView)

        // Header
        modelNameView.text = displayName
        setInteractChip()
        setLabelIconTint()
        ImageViewCompat.setImageTintList(
            closeButton,
            ColorStateList.valueOf(ContextCompat.getColor(context, R.color.danger))
        )
        interactButton.setOnClickListener { toggleMode() }
        labelButton.setOnClickListener { toggleLabels() }
        closeButton.setOnClickListener { onClose(this) }

        // Layout: header on top, preview fills the rest
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        previewFrame.setBackgroundColor(ContextCompat.getColor(context, R.color.preview_bg))
        previewFrame.addView(
            surfaceView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        previewFrame.addView(
            overlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        addView(previewFrame, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    // ---------- Loading ----------

    fun loadModel() {
        val bytes = context.assets.open(assetPath).use { it.readBytes() }
        val labelDefs = GlbLabelParser.parse(bytes)

        val buffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
        buffer.put(bytes)
        buffer.flip()

        val loaded = assetLoader.createAsset(buffer) ?: error("createAsset failed")
        resourceLoader.loadResources(loaded)
        loaded.releaseSourceData()
        scene.addEntities(loaded.entities)
        asset = loaded

        val box = loaded.boundingBox
        modelCenter = box.center
        val h = box.halfExtent
        val radius = sqrt(h[0] * h[0] + h[1] * h[1] + h[2] * h[2]).coerceAtLeast(1e-4f)
        baseScale = 0.5f / radius

        val tm = engine.transformManager
        rootInstance = tm.getInstance(loaded.root)

        // Resolve label nodes to entities; skip any that are missing.
        val resolved = labelDefs.mapNotNull { def ->
            val entity = loaded.getFirstEntityByName(def.nodeName)
            if (entity != 0 && tm.hasComponent(entity)) def.text to entity else null
        }
        labelTexts = resolved.map { it.first }
        labelInstances = IntArray(resolved.size) { tm.getInstance(resolved[it].second) }
        labelPoints = FloatArray(resolved.size * 2)
        overlay.setLabels(labelTexts, labelPoints)

        applyTransform()
    }

    // ---------- Camera ----------

    private fun updateCamera(width: Int, height: Int) {
        viewW = width
        viewH = height
        val aspect = width.toFloat() / height.toFloat()

        // Keep the model fully visible on both axes, whatever the card shape.
        val tanY = tan(Math.toRadians(FOV_Y / 2.0)).toFloat()
        val tanX = tanY * aspect
        val distance = FIT_RADIUS / min(tanX, tanY)

        camera.setProjection(FOV_Y, aspect.toDouble(), NEAR, FAR, Camera.Fov.VERTICAL)
        camera.lookAt(0.0, 0.0, distance.toDouble(), 0.0, 0.0, 0.0, 0.0, 1.0, 0.0)

        // Same camera, mirrored in software for label projection.
        android.opengl.Matrix.setLookAtM(
            viewMatrix, 0, 0f, 0f, distance, 0f, 0f, 0f, 0f, 1f, 0f
        )
        android.opengl.Matrix.perspectiveM(
            projMatrix, 0, FOV_Y.toFloat(), aspect, NEAR.toFloat(), FAR.toFloat()
        )
        android.opengl.Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        updateLabelPoints()
    }

    // ---------- Transform & labels ----------

    private fun applyTransform() {
        if (asset == null) return
        android.opengl.Matrix.setIdentityM(transform, 0)
        android.opengl.Matrix.rotateM(transform, 0, rotX, 1f, 0f, 0f)
        android.opengl.Matrix.rotateM(transform, 0, rotY, 0f, 1f, 0f)
        val s = baseScale * userScale
        android.opengl.Matrix.scaleM(transform, 0, s, s, s)
        android.opengl.Matrix.translateM(
            transform, 0, -modelCenter[0], -modelCenter[1], -modelCenter[2]
        )

        engine.transformManager.setTransform(rootInstance, transform)
        updateLabelPoints()
        overlay.invalidate()
        markDirty()
    }

    private fun updateLabelPoints() {
        if (asset == null || viewW <= 0 || viewH <= 0) return
        val tm = engine.transformManager
        for (i in labelInstances.indices) {
            tm.getWorldTransform(labelInstances[i], worldTmp)
            // Translation is the last column of a column-major 4x4 matrix.
            vecIn[0] = worldTmp[12]
            vecIn[1] = worldTmp[13]
            vecIn[2] = worldTmp[14]
            vecIn[3] = 1f
            android.opengl.Matrix.multiplyMV(vecOut, 0, vpMatrix, 0, vecIn, 0)

            val w = vecOut[3]
            if (w <= 0f) {
                labelPoints[2 * i] = Float.NaN
                labelPoints[2 * i + 1] = Float.NaN
                continue
            }
            val ndcX = vecOut[0] / w
            val ndcY = vecOut[1] / w
            labelPoints[2 * i] = (ndcX + 1f) * 0.5f * viewW
            labelPoints[2 * i + 1] = (1f - ndcY) * 0.5f * viewH
        }
    }

    private fun toggleLabels() {
        labelsVisible = !labelsVisible
        overlay.labelsVisible = labelsVisible
        setLabelIconTint()
    }

    // ---------- Header styling ----------

    private fun setInteractChip() {
        val isInteraction = mode == Mode.INTERACTION
        interactButton.text = if (isInteraction) "Interact" else "Normal"
        val bg = if (isInteraction) R.color.accent_blue else R.color.chip_normal
        val fg = if (isInteraction) R.color.bg_app else R.color.text_primary
        interactButton.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(context, bg))
        interactButton.setTextColor(ContextCompat.getColor(context, fg))
    }

    private fun setLabelIconTint() {
        val color = if (labelsVisible) R.color.accent_teal else R.color.text_secondary
        ImageViewCompat.setImageTintList(
            labelButton,
            ColorStateList.valueOf(ContextCompat.getColor(context, color))
        )
    }

    // ---------- Rendering ----------

    private fun markDirty() {
        dirty = true
    }

    fun renderIfDirty(renderer: Renderer, frameTimeNanos: Long) {
        if (!dirty || !uiHelper.isReadyToRender) return
        val sc = swapChain ?: return
        if (renderer.beginFrame(sc, frameTimeNanos)) {
            renderer.render(filamentView)
            renderer.endFrame()
            dirty = false
        }
    }

    // ---------- Touch handling ----------

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastRawX = event.rawX
                lastRawY = event.rawY
                bringToFront()
            }

            MotionEvent.ACTION_POINTER_UP -> {
                // Remaining finger becomes the reference point, so the card doesn't jump.
                val remaining = if (event.actionIndex == 0) 1 else 0
                lastRawX = event.getRawX(remaining)
                lastRawY = event.getRawY(remaining)
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - lastRawX
                val dy = event.rawY - lastRawY
                lastRawX = event.rawX
                lastRawY = event.rawY

                if (event.pointerCount > 1 || scaleDetector.isInProgress) return true

                if (mode == Mode.NORMAL) {
                    moveBy(dx, dy)
                } else {
                    rotY += dx * ROTATE_SPEED
                    rotX += dy * ROTATE_SPEED
                    applyTransform()
                }
            }
        }
        return true
    }

    private fun moveBy(dx: Float, dy: Float) {
        val parentView = parent as? View ?: return
        val keepVisible = dp(40f)
        val minX = -width + keepVisible
        val maxX = parentView.width - keepVisible
        val minY = -height + keepVisible
        val maxY = parentView.height - keepVisible
        translationX = (translationX + dx).coerceIn(minX, max(minX, maxX))
        translationY = (translationY + dy).coerceIn(minY, max(minY, maxY))
    }

    private fun resizeBy(factor: Float) {
        val lp = layoutParams as? FrameLayout.LayoutParams ?: return
        val parentView = parent as? View ?: return
        val newW = (lp.width * factor).roundToInt()
            .coerceIn(minSizePx, max(minSizePx, parentView.width))
        val newH = (lp.height * factor).roundToInt()
            .coerceIn(minSizePx, max(minSizePx, parentView.height))
        lp.width = newW
        lp.height = newH
        layoutParams = lp // triggers layout; the surface resize refits the camera
    }

    private fun zoomBy(factor: Float) {
        userScale = (userScale * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        applyTransform()
    }

    private fun toggleMode() {
        mode = if (mode == Mode.NORMAL) Mode.INTERACTION else Mode.NORMAL
        setInteractChip()
    }

    // ---------- Cleanup ----------

    fun destroy() {
        uiHelper.detach()            // also destroys the swap chain via the callback
        engine.flushAndWait()

        asset?.let {
            scene.removeEntities(it.entities)
            assetLoader.destroyAsset(it)
        }
        asset = null

        engine.destroyView(filamentView)
        engine.destroyScene(scene)
        engine.destroySkybox(skybox)
        engine.destroyCameraComponent(cameraEntity)
        EntityManager.get().destroy(cameraEntity)
        engine.destroyEntity(lightEntity)
    }
}