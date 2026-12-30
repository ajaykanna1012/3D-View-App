package com.app.filements

import android.os.Bundle
import android.view.Choreographer
import android.widget.Button
import android.widget.FrameLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.app.filaments.R
import com.google.android.filament.EntityManager
import com.google.android.filament.Engine
import com.google.android.filament.Filament
import com.google.android.filament.Renderer
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider

class MainActivity : AppCompatActivity() {

    companion object {
        init {
            Filament.init()
            Gltfio.init()
        }

        private const val CARD_WIDTH_DP = 300
        private const val CARD_HEIGHT_DP = 260
        private const val CASCADE_STEP_DP = 24
    }

    private lateinit var canvas: FrameLayout
    private lateinit var engine: Engine
    private lateinit var renderer: Renderer
    private lateinit var materialProvider: UbershaderProvider
    private lateinit var assetLoader: AssetLoader
    private lateinit var resourceLoader: ResourceLoader

    private val containers = mutableListOf<ModelContainer>()
    private var spawnCount = 0

    private val modelFiles: List<String> by lazy {
        assets.list("models")
            ?.filter { it.endsWith(".glb", ignoreCase = true) }
            ?.sorted()
            ?: emptyList()
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            // Only containers whose content changed are re-rendered.
            for (container in containers) {
                container.renderIfDirty(renderer, frameTimeNanos)
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        canvas = findViewById(R.id.canvas)
        findViewById<Button>(R.id.addModelButton).setOnClickListener {
            showModelPicker()
        }

        engine = Engine.create()
        renderer = engine.createRenderer()
        materialProvider = UbershaderProvider(engine)
        assetLoader = AssetLoader(engine, materialProvider, EntityManager.get())
        resourceLoader = ResourceLoader(engine, true)
    }

    override fun onResume() {
        super.onResume()
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    override fun onPause() {
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        super.onPause()
    }

    private fun showModelPicker() {
        if (modelFiles.isEmpty()) return
        val names = modelFiles.map { it.substringBeforeLast('.') }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Add model")
            .setItems(names) { _, which -> addContainer(modelFiles[which]) }
            .show()
    }

    private fun addContainer(fileName: String) {
        val density = resources.displayMetrics.density

        val container = ModelContainer(
            context = this,
            engine = engine,
            assetLoader = assetLoader,
            resourceLoader = resourceLoader,
            displayName = fileName,
            assetPath = "models/$fileName",
            onClose = { removeContainer(it) }
        )

        val lp = FrameLayout.LayoutParams(
            (CARD_WIDTH_DP * density).toInt(),
            (CARD_HEIGHT_DP * density).toInt()
        )
        canvas.addView(container, lp)

        // Cascade new cards so they don't stack exactly on top of each other.
        val offset = spawnCount * CASCADE_STEP_DP * density
        container.translationX = offset
        container.translationY = offset
        spawnCount++

        try {
            container.loadModel()
        } catch (e: Exception) {
            android.util.Log.e("Filament", "Failed to load $fileName", e)
            canvas.removeView(container)
            container.destroy()
            return
        }

        containers += container
    }

    private fun removeContainer(container: ModelContainer) {
        containers.remove(container)
        canvas.removeView(container)
        container.destroy()
    }

    override fun onDestroy() {
        containers.forEach { it.destroy() }
        containers.clear()

        if (::assetLoader.isInitialized) {
            assetLoader.destroy()
            resourceLoader.destroy()
            materialProvider.destroyMaterials()
            engine.destroyRenderer(renderer)
            engine.destroy()
        }
        super.onDestroy()
    }
}