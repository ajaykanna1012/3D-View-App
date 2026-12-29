package com.app.glance

import android.os.Bundle
import android.opengl.Matrix
import com.google.android.filament.TransformManager
import kotlin.math.max
import kotlin.math.tan
import kotlin.math.atan
import kotlin.math.PI
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceView
import androidx.appcompat.app.AppCompatActivity

import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.LightManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.Skybox
import com.google.android.filament.SwapChain
import com.google.android.filament.Viewport
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.android.UiHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import com.google.android.filament.gltfio.FilamentAsset
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.sqrt
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import kotlin.math.hypot
class MainActivity : AppCompatActivity() {

    private lateinit var surfaceView: SurfaceView

    private lateinit var engine: Engine
    private lateinit var renderer: Renderer
    private lateinit var scene: Scene
    private lateinit var filamentView: com.google.android.filament.View
    private lateinit var camera: Camera
    private lateinit var skybox: Skybox
    private lateinit var uiHelper: UiHelper
    private var isBulbLoaded = false
    private var swapChain: SwapChain? = null
    private lateinit var materialProvider: UbershaderProvider
    private lateinit var assetLoader: AssetLoader
    private lateinit var resourceLoader: ResourceLoader
    private var bulbAsset: FilamentAsset? = null
    private var lightEntity = 0

    private val modelAssets = mutableListOf<FilamentAsset>()
    private var areModelsLoaded = false
    private var initialPinchDistance = 0f
    private var initialModelScale = 1f
    private var isTouchActive = false
    private data class ModelItem(
        val asset: FilamentAsset,
        val rootInstance: Int,
        val center: FloatArray,
        val baseScale: Float,
        var x: Float,
        var y: Float,
        var userScale: Float = 1f
    )

    private val models = mutableListOf<ModelItem>()

    private var cameraDistance = 5.0
    private var selectedModel: ModelItem? = null

    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private val frameCallback: Choreographer.FrameCallback =
        object : Choreographer.FrameCallback {

            override fun doFrame(frameTimeNanos: Long) {

                val currentSwapChain = swapChain

                if (uiHelper.isReadyToRender && currentSwapChain != null) {
                    if (renderer.beginFrame(currentSwapChain, frameTimeNanos)) {
                        renderer.render(filamentView)
                        renderer.endFrame()
                    }
                }

                Choreographer.getInstance().postFrameCallback(this)
            }
        }

    companion object {
        init {
            Filament.init()
            Gltfio.init()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.activity_main)

        surfaceView = findViewById(R.id.filamentSurface)

        setupFilament()
    }

    private fun setupFilament() {

        // 1. Create Engine
        engine = Engine.create()

        // 2. Create Renderer
        renderer = engine.createRenderer()

        // 3. Create Scene
        scene = engine.createScene()
// Material provider
        materialProvider = UbershaderProvider(engine)

// GLB asset loader
        assetLoader = AssetLoader(
            engine,
            materialProvider,
            EntityManager.get()
        )

// GLB resource loader
        resourceLoader = ResourceLoader(engine, true)

// Add directional light
        lightEntity = EntityManager.get().create()

        LightManager.Builder(LightManager.Type.SUN)
            .color(1.0f, 1.0f, 1.0f)
            .intensity(100000.0f)
            .direction(0.0f, -1.0f, -1.0f)
            .castShadows(true)
            .build(engine, lightEntity)

        scene.addEntity(lightEntity)
        // 4. Create Camera
        camera = engine.createCamera(
            engine.entityManager.create()
        )

        // 5. Create Filament View
        filamentView = engine.createView()

        filamentView.camera = camera
        filamentView.scene = scene

        // 6. Set background
        skybox = Skybox.Builder()
            .color(0.08f, 0.08f, 0.08f, 1.0f)
            .build(engine)

        scene.skybox = skybox

        // 7. Configure camera position
        camera.lookAt(
            0.0, 0.0, 4.0,
            0.0, 0.0, 0.0,
            0.0, 1.0, 0.0
        )

        // 8. Connect Filament to SurfaceView
        uiHelper = UiHelper(
            UiHelper.ContextErrorPolicy.DONT_CHECK
        )

        uiHelper.setRenderCallback(object : UiHelper.RendererCallback {

            override fun onNativeWindowChanged(surface: Surface) {

                swapChain?.let {
                    engine.destroySwapChain(it)
                }

                swapChain = engine.createSwapChain(
                    surface,
                    uiHelper.swapChainFlags
                )
            }

            override fun onDetachedFromSurface() {

                swapChain?.let {
                    engine.destroySwapChain(it)
                    engine.flushAndWait()
                    swapChain = null
                }
            }

            override fun onResized(width: Int, height: Int) {

                if (width <= 0 || height <= 0) return

                filamentView.viewport = Viewport(
                    0,
                    0,
                    width,
                    height
                )

                val aspectRatio = width.toDouble() / height.toDouble()

                camera.setProjection(
                    45.0,
                    aspectRatio,
                    0.1,
                    100.0,
                    Camera.Fov.VERTICAL
                )

                if (!areModelsLoaded) {
                    areModelsLoaded = true
                    loadAllModels(width, height)
                }
            }
        })

        uiHelper.attachTo(surfaceView)
        surfaceView.setOnTouchListener { _, event ->
            handleModelTouch(event)
        }
    }
    private fun loadBulbModel(width: Int, height: Int){
        try {
            // Read GLB from assets
            val modelBytes = assets.open("models/Bulb.glb").use {
                it.readBytes()
            }

            // Create a direct ByteBuffer
            val buffer = ByteBuffer.allocateDirect(modelBytes.size)
            buffer.put(modelBytes)
            buffer.flip()

            // Create Filament asset
            val asset = assetLoader.createAsset(buffer)

            if (asset == null) {
                android.util.Log.e("Filament", "Failed to create Bulb asset")
                return
            }

            // Load model resources
            resourceLoader.loadResources(asset)

            // Release source data after loading
            asset.releaseSourceData()

            // Add model entities to the scene
            scene.addEntities(asset.entities)
            android.util.Log.d(
                "Filament",
                "Bounds center: ${asset.boundingBox.center.contentToString()}"
            )

            android.util.Log.d(
                "Filament",
                "Bounds halfExtent: ${asset.boundingBox.halfExtent.contentToString()}"
            )

            android.util.Log.d(
                "Filament",
                "Surface size: ${surfaceView.width} x ${surfaceView.height}"
            )
            bulbAsset = asset
            android.util.Log.d(
                "Filament",
                "Model entities: ${asset.entities.size}"
            )
            fitCameraToAsset(asset, width, height)
            android.util.Log.d("Filament", "Bulb model loaded successfully")

        } catch (e: Exception) {
            android.util.Log.e("Filament", "Bulb loading failed", e)
        }
    }
    private fun loadAllModels(width: Int, height: Int) {

        try {
            val modelFiles = assets.list("models")
                ?.filter { it.endsWith(".glb", ignoreCase = true) }
                ?.sorted()
                ?: emptyList()

            if (modelFiles.isEmpty()) {
                android.util.Log.e("Filament", "No GLB files found")
                return
            }

            android.util.Log.d(
                "Filament",
                "Found ${modelFiles.size} GLB files: $modelFiles"
            )

            val transformManager = engine.transformManager

            modelFiles.forEachIndexed { index, fileName ->

                val modelBytes = assets.open("models/$fileName").use {
                    it.readBytes()
                }

                val buffer = ByteBuffer.allocateDirect(modelBytes.size)
                buffer.put(modelBytes)
                buffer.flip()

                val asset = assetLoader.createAsset(buffer)

                if (asset == null) {
                    android.util.Log.e(
                        "Filament",
                        "Failed to load $fileName"
                    )
                    return@forEachIndexed
                }

                resourceLoader.loadResources(asset)
                asset.releaseSourceData()

                scene.addEntities(asset.entities)

                // Normalize each model to approximately one world unit.
//                modelAssets.add(asset)
                val bounds = asset.boundingBox
                val half = bounds.halfExtent
                val center = bounds.center

                val largestDimension = maxOf(
                    half[0] * 2f,
                    half[1] * 2f,
                    half[2] * 2f
                ).coerceAtLeast(0.001f)

                val baseScale = 1f / largestDimension

                val column = index % 2
                val row = index / 2

                val x = (column - 0.5f) * 1.7f
                val y = (1 - row) * 1.7f

                val rootInstance =
                    transformManager.getInstance(asset.root)

                val model = ModelItem(
                    asset = asset,
                    rootInstance = rootInstance,
                    center = floatArrayOf(
                        center[0],
                        center[1],
                        center[2]
                    ),
                    baseScale = baseScale,
                    x = x,
                    y = y
                )

                models.add(model)

                applyModelTransform(model)

                android.util.Log.d(
                    "Filament",
                    "Model added: $fileName"
                )
            }

            fitCameraToModels(width, height)

            android.util.Log.d(
                "Filament",
                "Total loaded models: ${modelAssets.size}"
            )

        } catch (e: Exception) {
            android.util.Log.e(
                "Filament",
                "Multiple model loading failed",
                e
            )
        }
    }
    private fun fitCameraToModels(width: Int, height: Int) {

        val aspectRatio = width.toDouble() / height.toDouble()

        val verticalFov = 45.0 * PI / 180.0

        val horizontalFov = 2.0 * atan(
            tan(verticalFov / 2.0) * aspectRatio
        )

        // Grid dimensions for two columns and three rows.
        val totalWidth = 2.7
        val totalHeight = 4.4

        val horizontalDistance =
            (totalWidth / 2.0) / tan(horizontalFov / 2.0)

        val verticalDistance =
            (totalHeight / 2.0) / tan(verticalFov / 2.0)

        val distance = maxOf(
            horizontalDistance,
            verticalDistance
        ) * 1.2
        cameraDistance = distance
        camera.lookAt(
            0.0, 0.0, distance,
            0.0, 0.0, 0.0,
            0.0, 1.0, 0.0
        )

        android.util.Log.d(
            "Filament",
            "Multi-model camera distance: $distance"
        )
    }
    private fun fitCameraToAsset(
        asset: FilamentAsset,
        width: Int,
        height: Int
    ) {

        val bounds = asset.boundingBox

        val center = bounds.center
        val halfExtent = bounds.halfExtent

        val centerX = center[0].toDouble()
        val centerY = center[1].toDouble()
        val centerZ = center[2].toDouble()

        val halfX = halfExtent[0].toDouble()
        val halfY = halfExtent[1].toDouble()
        val halfZ = halfExtent[2].toDouble()

        // Calculate bounding sphere radius
        val radius = sqrt(
            halfX * halfX +
                    halfY * halfY +
                    halfZ * halfZ
        )

        // Camera vertical field of view
        val verticalFov = 45.0 * PI / 180.0

        val aspectRatio = width.toDouble() / height.toDouble()

        val horizontalFov = 2.0 * atan(
            tan(verticalFov / 2.0) * aspectRatio
        )

        val limitingFov = minOf(verticalFov, horizontalFov)

        // Add some space around the model
        val distance = (radius / tan(limitingFov / 2.0)) * 1.3
        android.util.Log.d(
            "Filament",
            "Camera distance: $distance"
        )
        camera.lookAt(
            centerX,
            centerY,
            centerZ + distance,
            centerX,
            centerY,
            centerZ,
            0.0,
            1.0,
            0.0
        )

        android.util.Log.d(
            "Filament",
            "Camera fitted. Distance: $distance"
        )
    }
    private fun applyModelTransform(model: ModelItem) {

        val transform = FloatArray(16)

        Matrix.setIdentityM(transform, 0)

        Matrix.translateM(
            transform, 0,
            model.x,
            model.y,
            0f
        )

        val finalScale = model.baseScale * model.userScale

        Matrix.scaleM(
            transform, 0,
            finalScale,
            finalScale,
            finalScale
        )

        Matrix.translateM(
            transform, 0,
            -model.center[0],
            -model.center[1],
            -model.center[2]
        )

        engine.transformManager.setTransform(
            model.rootInstance,
            transform
        )
    }

    private fun handleModelTouch(event: MotionEvent): Boolean {

        when (event.actionMasked) {

            MotionEvent.ACTION_DOWN -> {

                isTouchActive = true
                selectedModel = null

                val downX = event.x
                val downY = event.y

                lastTouchX = downX
                lastTouchY = downY

                // Filament picking uses bottom-left Y origin.
                filamentView.pick(
                    downX.toInt(),
                    surfaceView.height - downY.toInt(),
                    Handler(Looper.getMainLooper())
                ) { result ->

                    if (!isTouchActive) return@pick

                    val pickedEntity = result.renderable
                    android.util.Log.d(
                        "ModelPicking",
                        "Picked entity: $pickedEntity, depth=${result.depth}"
                    )

                    android.util.Log.d(
                        "ModelPicking",
                        "Renderable component exists: ${
                            engine.renderableManager.hasComponent(pickedEntity)
                        }"
                    )

                    android.util.Log.d(
                        "ModelPicking",
                        "Hit screen position: ${result.fragCoords.contentToString()}"
                    )
                    android.util.Log.d(
                        "ModelPicking",
                        "Touch: x=$downX, y=$downY"
                    )
                    android.util.Log.d(
                        "ModelPicking",
                        "Picked entity: $pickedEntity"
                    )

                    models.forEachIndexed { index, model ->

                        val renderables = model.asset.renderableEntities

                        android.util.Log.d(
                            "ModelPicking",
                            "Model $index: renderables=${renderables.size}, " +
                                    "contains=${renderables.contains(pickedEntity)}, " +
                                    "IDs=${renderables.contentToString()}"
                        )
                    }
                    android.util.Log.d(
                        "ModelPicking",
                        "Selected model index: ${models.indexOf(selectedModel)}"
                    )
                    selectedModel = models.firstOrNull { model ->
                        model.asset.renderableEntities.contains(pickedEntity)
                    }

                    android.util.Log.d(
                        "ModelPicking",
                        "Selected: ${selectedModel != null}"
                    )

                    if (selectedModel != null) {
                        lastTouchX = downX
                        lastTouchY = downY

                        android.util.Log.d(
                            "Filament",
                            "Selected model successfully"
                        )
                    }
                }

                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {

                val model = selectedModel ?: return true

                if (event.pointerCount >= 2) {

                    initialPinchDistance = pointerDistance(event)

                    initialModelScale = model.userScale
                }

                return true
            }

            MotionEvent.ACTION_MOVE -> {

                val model = selectedModel ?: return true

                if (event.pointerCount >= 2) {

                    val currentDistance = pointerDistance(event)

                    if (initialPinchDistance > 0f) {

                        val scaleFactor =
                            currentDistance / initialPinchDistance

                        model.userScale = (
                                initialModelScale * scaleFactor
                                ).coerceIn(0.25f, 4.0f)

                        applyModelTransform(model)
                    }

                    return true
                }

                // One finger: move selected model.
                val worldPerPixel =
                    (2.0 * cameraDistance *
                            kotlin.math.tan(Math.toRadians(22.5))) /
                            surfaceView.height.coerceAtLeast(1)

                val deltaX = event.x - lastTouchX
                val deltaY = event.y - lastTouchY

                model.x += (deltaX * worldPerPixel).toFloat()
                model.y -= (deltaY * worldPerPixel).toFloat()

                applyModelTransform(model)

                lastTouchX = event.x
                lastTouchY = event.y

                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                initialPinchDistance = 0f
                return true
            }

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {

                isTouchActive = false
                initialPinchDistance = 0f

                return true
            }
        }

        return true
    }

    private fun pointerDistance(event: MotionEvent): Float {

        if (event.pointerCount < 2) return 0f

        val dx = event.getX(0) - event.getX(1)
        val dy = event.getY(0) - event.getY(1)

        return hypot(dx, dy)
    }

    override fun onResume() {
        super.onResume()

        if (::uiHelper.isInitialized) {
            Choreographer.getInstance()
                .postFrameCallback(frameCallback)
        }
    }

    override fun onPause() {

        Choreographer.getInstance()
            .removeFrameCallback(frameCallback)

        super.onPause()
    }

    override fun onDestroy() {

        if (::uiHelper.isInitialized) {
            uiHelper.detach()
        }

        if (::engine.isInitialized) {
            engine.destroy()
        }

        super.onDestroy()
    }
}
