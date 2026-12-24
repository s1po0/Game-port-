package com.s1po0.modly.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.s1po0.modly.R
import com.s1po0.modly.util.Storage
import com.s1po0.modly.viewer.ViewerActivity
import java.io.File

/** Library: every mesh stored on this phone (generated, imported, reliefs, sample). */
class LibraryFragment : Fragment() {

    private val meshActions = MeshActions(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        meshActions.register()
    }
    private var adapter: MeshAdapter? = null
    private var recycler: RecyclerView? = null
    private var emptyText: TextView? = null
    private var statusText: TextView? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_library, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        recycler = view.findViewById(R.id.library_recycler)
        emptyText = view.findViewById(R.id.library_empty)
        statusText = view.findViewById(R.id.library_status)
        recycler?.layoutManager = GridLayoutManager(requireContext(), 3)
        view.findViewById<View>(R.id.library_btn_import).setOnClickListener { meshActions.launchImport() }
        view.findViewById<View>(R.id.library_btn_sample).setOnClickListener {
            meshActions.openSample { reload() }
        }
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    override fun onDestroy() {
        meshActions.shutdown()
        super.onDestroy()
    }

    private fun reload() {
        val ctx = requireContext()
        val files = try {
            Storage.listMeshFiles(ctx)
        } catch (_: Throwable) {
            emptyList()
        }
        adapter = MeshAdapter(
            files = files,
            onClick = { file -> startActivity(ViewerActivity.intent(ctx, file)) },
            onLongClick = { file -> showActions(file) },
        )
        recycler?.adapter = adapter
        emptyText?.visibility = if (files.isEmpty()) View.VISIBLE else View.GONE
        statusText?.text = if (files.isEmpty()) "" else "${files.size} mesh(es) on this phone"
    }

    private fun showActions(file: File) {
        val ctx = requireContext()
        val options = arrayOf("Open in 3D viewer", "Share file", "Delete")
        AlertDialog.Builder(ctx)
            .setTitle(file.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> startActivity(ViewerActivity.intent(ctx, file))
                    1 -> shareFile(file)
                    2 -> confirmDelete(file)
                }
            }
            .show()
    }

    private fun shareFile(file: File) {
        val ctx = requireContext()
        try {
            val uri = FileProvider.getUriForFile(ctx, "com.s1po0.modly.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/octet-stream"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Share mesh"))
        } catch (e: Exception) {
            ctx.toast("Share failed: ${e.message}", long = true)
        }
    }

    private fun confirmDelete(file: File) {
        val ctx = requireContext()
        AlertDialog.Builder(ctx)
            .setTitle("Delete mesh?")
            .setMessage("${file.name}\n${Storage.formatBytes(file.length())}")
            .setPositiveButton("Delete") { _, _ ->
                if (file.delete()) {
                    Storage.thumbFileFor(ctx, file)?.delete()
                    ctx.toast("Deleted ${file.name}")
                    reload()
                } else {
                    ctx.toast("Could not delete ${file.name}", long = true)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private class MeshAdapter(
        private val files: List<File>,
        private val onClick: (File) -> Unit,
        private val onLongClick: (File) -> Unit,
    ) : RecyclerView.Adapter<MeshAdapter.VH>() {

        class VH(view: View) : RecyclerView.ViewHolder(view) {
            val thumb: ImageView = view.findViewById(R.id.item_thumb)
            val name: TextView = view.findViewById(R.id.item_name)
            val meta: TextView = view.findViewById(R.id.item_meta)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_library_mesh, parent, false)
            return VH(v)
        }

        override fun getItemCount(): Int = files.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val file = files[position]
            val ctx = holder.itemView.context
            holder.name.text = file.name
            holder.meta.text =
                "${file.extension.uppercase()} · ${Storage.formatBytes(file.length())}"
            val thumbFile = Storage.thumbFileFor(ctx, file)
            val bmp = thumbFile?.let { decodeSmall(it) }
            if (bmp != null) {
                holder.thumb.setImageBitmap(bmp)
            } else {
                holder.thumb.setImageResource(R.drawable.ic_cube)
            }
            holder.itemView.setOnClickListener { onClick(file) }
            holder.itemView.setOnLongClickListener {
                onLongClick(file)
                true
            }
        }

        private fun decodeSmall(file: File): android.graphics.Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 320 || bounds.outHeight / sample > 320) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            return try {
                BitmapFactory.decodeFile(file.absolutePath, opts)
            } catch (_: Throwable) {
                null
            }
        }
    }
}
