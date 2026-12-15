package fr.delaguila.sunoexporter

import android.app.AlertDialog
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FilesFragment : Fragment() {

    private var files: List<StoredFile> = emptyList()
    private val selected = LinkedHashSet<String>()
    private lateinit var recycler: RecyclerView
    private lateinit var adapter: FileAdapter
    private lateinit var btnConvert: Button
    private lateinit var jobText: TextView
    private lateinit var jobProgress: ProgressBar

    private val importLauncher =
        registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNullOrEmpty()) return@registerForActivityResult
            viewLifecycleOwner.lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                for (uri in uris) {
                    val name = queryDisplayName(uri) ?: continue
                    val mime = requireContext().contentResolver.getType(uri) ?: "application/octet-stream"
                    val out = Store.insert(requireContext(), name, mime) ?: continue
                    try {
                        requireContext().contentResolver.openInputStream(uri)?.use { ins ->
                            requireContext().contentResolver.openOutputStream(out)?.use { ins.copyTo(it) }
                        }
                        Store.finish(requireContext(), out)
                    } catch (_: Exception) {
                        Store.delete(requireContext(), out)
                    }
                }
                withContext(kotlinx.coroutines.Dispatchers.Main) { reload() }
            }
        }

    private fun queryDisplayName(uri: Uri): String? {
        val proj = arrayOf(android.provider.OpenableColumns.DISPLAY_NAME)
        requireContext().contentResolver.query(uri, proj, null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View =
        inflater.inflate(R.layout.fragment_files, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        recycler = view.findViewById(R.id.file_list)
        btnConvert = view.findViewById(R.id.btn_convert)
        jobText = view.findViewById(R.id.job_text)
        jobProgress = view.findViewById(R.id.job_progress)
        val btnAll = view.findViewById<Button>(R.id.btn_files_all)
        val btnImport = view.findViewById<Button>(R.id.btn_import)

        btnImport.setOnClickListener { importLauncher.launch(arrayOf("*/*")) }

        adapter = FileAdapter()
        recycler.layoutManager = LinearLayoutManager(requireContext())
        recycler.adapter = adapter

        btnAll.setOnClickListener {
            val audio = files.filter { it.ext in setOf("m4a", "wav") }
            if (audio.isNotEmpty() && audio.all { selected.contains(it.uri.toString()) }) selected.clear()
            else audio.forEach { selected.add(it.uri.toString()) }
            updateButtons()
            adapter.notifyDataSetChanged()
        }

        btnConvert.setOnClickListener {
            val uris = selected.toList()
            if (uris.isEmpty()) return@setOnClickListener
            ExportService.convertFiles(requireContext(), uris)
            Toast.makeText(requireContext(), getString(R.string.convert_started, uris.size), Toast.LENGTH_SHORT).show()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            var wasRunning = false
            ExportService.state.collect { st ->
                if (st.running) {
                    wasRunning = true
                    jobProgress.visibility = View.VISIBLE
                    jobProgress.max = if (st.total > 0) st.total else 1
                    jobProgress.progress = st.current
                    jobText.text = st.message
                } else {
                    jobProgress.visibility = View.GONE
                    jobText.text = if (st.errors.isEmpty()) st.message
                        else st.errors.joinToString("\n").take(300)
                    if (st.message.isNotEmpty()) reload()
                    // Pop-up de fin de traitement (export ou conversion).
                    if (wasRunning && st.message.isNotEmpty() && isResumed) {
                        wasRunning = false
                        val body = if (st.errors.isEmpty()) "Aucune erreur."
                            else st.errors.joinToString("\n").take(1000)
                        androidx.appcompat.app.AlertDialog.Builder(requireContext())
                            .setTitle(st.message)
                            .setMessage(body)
                            .setPositiveButton(android.R.string.ok, null)
                            .show()
                    } else if (wasRunning) {
                        wasRunning = false
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        view?.findViewById<TextView>(R.id.folder_hint)?.text =
            "Dossier ${Store.folderLabel(requireContext())}"
        reload()
    }

    private fun reload() {
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val list = Store.list(requireContext())
            withContext(kotlinx.coroutines.Dispatchers.Main) {
                files = list
                selected.retainAll(list.map { it.uri.toString() }.toSet())
                adapter.notifyDataSetChanged()
                updateButtons()
            }
        }
    }

    private fun updateButtons() {
        btnConvert.text = getString(R.string.convert_n, selected.size)
    }

    inner class FileAdapter : RecyclerView.Adapter<FileAdapter.VH>() {
        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val check: CheckBox = v.findViewById(R.id.file_check)
            val icon: ImageView = v.findViewById(R.id.file_icon)
            val name: TextView = v.findViewById(R.id.file_name)
            val size: TextView = v.findViewById(R.id.file_size)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_file, parent, false)
            return VH(v)
        }

        override fun getItemCount(): Int = files.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val f = files[holder.bindingAdapterPosition]
            holder.name.text = f.name
            holder.size.text = formatBytes(f.size)
            holder.icon.setImageResource(
                when (f.ext) {
                    "mp3" -> R.drawable.ic_mp3
                    "txt" -> R.drawable.ic_txt
                    else -> R.drawable.ic_m4a
                }
            )
            val selectable = f.ext in setOf("m4a", "wav")
            holder.check.visibility = if (selectable) View.VISIBLE else View.INVISIBLE
            holder.check.setOnCheckedChangeListener(null)
            holder.check.isChecked = selected.contains(f.uri.toString())
            holder.check.setOnCheckedChangeListener { _, checked ->
                if (checked) selected.add(f.uri.toString()) else selected.remove(f.uri.toString())
                updateButtons()
            }
            holder.itemView.setOnLongClickListener {
                AlertDialog.Builder(requireContext())
                    .setTitle(f.name)
                    .setItems(arrayOf(getString(R.string.delete_file))) { _, _ ->
                        Store.delete(requireContext(), f.uri)
                        reload()
                    }
                    .show()
                true
            }
            if (f.ext == "mp3") {
                holder.itemView.setOnClickListener { openInExplorer(f) }
            }
        }

        /** Clic sur un MP3 : ouvre le dossier contenant dans l'explorateur système. */
        private fun openInExplorer(file: StoredFile) {
            val ctx = requireContext()
            val folder: android.net.Uri? = runCatching {
                val treeUriStr = Prefs.exportTreeUri(ctx)
                if (treeUriStr != null) {
                    val treeUri = android.net.Uri.parse(treeUriStr)
                    val docId = android.provider.DocumentsContract.getDocumentId(file.uri)
                    val parent = docId.substringBeforeLast('/', "")
                    if (parent.isEmpty()) treeUri
                    else android.provider.DocumentsContract.buildDocumentUri(treeUri.authority, parent)
                } else {
                    android.net.Uri.parse(
                        "content://com.android.externalstorage.documents/document/primary%3ADownload%2FSunoExport"
                    )
                }
            }.getOrNull()
            val openFolder = folder?.let {
                android.content.Intent(android.content.Intent.ACTION_VIEW)
                    .setDataAndType(it, "vnd.android.document/directory")
                    .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                startActivity(openFolder!!)
            } catch (_: Exception) {
                // Repli : lire le MP3 lui-même (lecteur audio).
                runCatching {
                    startActivity(
                        android.content.Intent(android.content.Intent.ACTION_VIEW)
                            .setDataAndType(file.uri, "audio/mpeg")
                            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    )
                }.onFailure {
                    if (isResumed) Toast.makeText(ctx, "Explorateur de fichiers indisponible", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun formatBytes(b: Long): String = when {
        b >= 1_000_000 -> String.format("%.1f Mo", b / 1_000_000.0)
        b >= 1_000 -> String.format("%.0f Ko", b / 1_000.0)
        else -> "$b o"
    }
}
