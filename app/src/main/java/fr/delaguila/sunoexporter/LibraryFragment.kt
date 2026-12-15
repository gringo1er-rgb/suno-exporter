package fr.delaguila.sunoexporter

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import kotlinx.coroutines.launch

class LibraryFragment : Fragment() {

    private lateinit var api: SunoApi
    private val clips = LinkedHashMap<String, Clip>()
    private val selected = LinkedHashSet<String>()
    private var workspaces: List<Workspace> = emptyList()
    private var cursors = HashMap<String, String?>()
    private var doneWorkspaces = HashSet<String>()
    private var loading = false
    private var filterQuery = ""

    private lateinit var recycler: RecyclerView
    private lateinit var adapter: ClipAdapter
    private lateinit var spinner: Spinner
    private lateinit var refresh: SwipeRefreshLayout
    private lateinit var progress: ProgressBar
    private lateinit var btnExport: Button
    private lateinit var statusText: TextView

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View =
        inflater.inflate(R.layout.fragment_library, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        api = SunoApi(requireContext())
        recycler = view.findViewById(R.id.clip_list)
        spinner = view.findViewById(R.id.workspace_spinner)
        refresh = view.findViewById(R.id.swipe)
        progress = view.findViewById(R.id.progress)
        btnExport = view.findViewById(R.id.btn_export)
        statusText = view.findViewById(R.id.library_status)
        val search = view.findViewById<EditText>(R.id.search)
        val btnAll = view.findViewById<Button>(R.id.btn_select_all)
        val btnReload = view.findViewById<ImageButton>(R.id.btn_reload)

        adapter = ClipAdapter(clips.values.toMutableList(), filterQuery) { clip, checked ->
            if (checked) selected.add(clip.id) else selected.remove(clip.id)
            updateExportButton()
        }
        recycler.layoutManager = LinearLayoutManager(requireContext())
        recycler.adapter = adapter
        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as LinearLayoutManager
                if (lm.findLastVisibleItemPosition() >= adapter.itemCount - 5) maybeLoadMore()
            }
        })

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                filterQuery = s?.toString()?.trim()?.lowercase() ?: ""
                rebuildAdapter()
            }
        })

        btnAll.setOnClickListener {
            val visible = filteredClips()
            val allSelected = visible.isNotEmpty() && visible.all { selected.contains(it.id) }
            visible.forEach { if (allSelected) selected.remove(it.id) else selected.add(it.id) }
            rebuildAdapter()
        }

        btnExport.setOnClickListener {
            val toExport = selected.mapNotNull { clips[it] }
            if (toExport.isEmpty()) return@setOnClickListener
            ExportService.exportClips(requireContext(), toExport)
            Toast.makeText(requireContext(), getString(R.string.export_started, toExport.size), Toast.LENGTH_SHORT).show()
        }

        btnReload.setOnClickListener { lifecycleScope.launch { loadWorkspaces() } }

        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) = resetAndLoad()
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }

        refresh.setOnRefreshListener { lifecycleScope.launch { loadWorkspaces() } }

        if (ctx().sessionCookie() == null) {
            statusText.text = getString(R.string.not_logged_in)
        } else {
            lifecycleScope.launch { loadWorkspaces() }
        }
    }

    private fun ctx() = requireContext()

    private fun selectedWorkspaceId(): String? {
        val pos = spinner.selectedItemPosition
        if (pos <= 0) return null // "Toutes"
        return workspaces.getOrNull(pos - 1)?.id
    }

    private suspend fun loadWorkspaces() {
        if (ctx().sessionCookie() == null) {
            statusText.text = getString(R.string.not_logged_in)
            refresh.isRefreshing = false
            return
        }
        statusText.text = getString(R.string.loading_workspaces)
        try {
            workspaces = api.workspaces()
            val names = ArrayList<String>()
            names.add(getString(R.string.all_workspaces))
            workspaces.forEach { names.add("${it.name} (${if (it.clipCount >= 0) it.clipCount else "?"})") }
            adapterSpinner(names)
            statusText.text = if (workspaces.isEmpty()) getString(R.string.no_workspaces) else ""
            resetAndLoad()
        } catch (e: Exception) {
            statusText.text = getString(R.string.error_fmt, e.message ?: "?")
        } finally {
            refresh.isRefreshing = false
        }
    }

    private fun adapterSpinner(names: List<String>) {
        val prev = spinner.selectedItemPosition
        spinner.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, names)
        if (prev in names.indices) spinner.setSelection(prev)
    }

    private fun resetAndLoad() {
        clips.clear()
        selected.clear()
        cursors.clear()
        doneWorkspaces.clear()
        rebuildAdapter()
        updateExportButton()
        maybeLoadMore()
    }

    private fun maybeLoadMore() {
        if (loading) return
        loading = true
        progress.visibility = View.VISIBLE
        lifecycleScope.launch {
            try {
                loadNextPage()
            } catch (e: Exception) {
                statusText.text = getString(R.string.error_fmt, e.message ?: "?")
            } finally {
                loading = false
                progress.visibility = View.GONE
            }
        }
    }

    private suspend fun loadNextPage() {
        val wsId = selectedWorkspaceId()
        if (wsId != null) {
            val (page, next) = api.feedPage(wsId, cursors[wsId])
            page.forEach { clips.putIfAbsent(it.id, it) }
            if (next == null) doneWorkspaces.add(wsId) else cursors[wsId] = next
        } else {
            // "Toutes": walk workspaces round-robin, one page each
            for (w in workspaces) {
                if (doneWorkspaces.contains(w.id)) continue
                val (page, next) = api.feedPage(w.id, cursors[w.id])
                page.forEach { clips.putIfAbsent(it.id, it) }
                if (next == null) doneWorkspaces.add(w.id) else cursors[w.id] = next
                break
            }
        }
        rebuildAdapter()
    }

    private fun filteredClips(): List<Clip> {
        if (filterQuery.isEmpty()) return clips.values.toList()
        return clips.values.filter {
            it.title.lowercase().contains(filterQuery) ||
                it.artist.lowercase().contains(filterQuery) ||
                it.tags.lowercase().contains(filterQuery)
        }
    }

    private fun rebuildAdapter() {
        adapter.update(filteredClips())
        statusText.text = if (clips.isEmpty() && filterQuery.isEmpty()) "" else statusText.text
    }

    private fun updateExportButton() {
        btnExport.text = getString(R.string.export_n, selected.size)
    }

    inner class ClipAdapter(
        private var items: MutableList<Clip>,
        private val query: String,
        private val onToggle: (Clip, Boolean) -> Unit
    ) : RecyclerView.Adapter<ClipAdapter.VH>() {

        fun update(newItems: List<Clip>) {
            items = newItems.toMutableList()
            notifyDataSetChanged()
        }

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val check: CheckBox = v.findViewById(R.id.clip_check)
            val title: TextView = v.findViewById(R.id.clip_title)
            val subtitle: TextView = v.findViewById(R.id.clip_subtitle)
            val duration: TextView = v.findViewById(R.id.clip_duration)
            val play: ImageButton = v.findViewById(R.id.clip_play)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_clip, parent, false)
            return VH(v)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val clip = items[holder.bindingAdapterPosition]
            holder.title.text = clip.title
            val sub = StringBuilder(clip.artist)
            if (clip.tags.isNotBlank()) sub.append(" · ").append(clip.tags)
            if (clip.model.isNotBlank()) sub.append(" · ").append(clip.model)
            holder.subtitle.text = sub
            val d = clip.duration.toInt()
            holder.duration.text = if (d > 0) String.format("%d:%02d", d / 60, d % 60) else "–:–"
            holder.check.setOnCheckedChangeListener(null)
            holder.check.isChecked = selected.contains(clip.id)
            holder.check.setOnCheckedChangeListener { _, checked -> onToggle(clip, checked) }
            holder.itemView.setOnClickListener { holder.check.isChecked = !holder.check.isChecked }
            bindPlayIcon(holder, clip)
            holder.play.setOnClickListener {
                lifecycleScope.launch {
                    try {
                        Player.toggle(requireContext(), api, clip)
                    } catch (e: Exception) {
                        if (isResumed) Toast.makeText(requireContext(),
                            getString(R.string.play_failed, e.message ?: e.javaClass.simpleName),
                            Toast.LENGTH_LONG).show()
                    }
                    refreshPlayIcons()
                }
                refreshPlayIcons()
            }
        }

        private fun bindPlayIcon(holder: ClipAdapter.VH, clip: Clip) {
            holder.play.setImageResource(
                when (val s = Player.state) {
                    is Player.State.Playing -> if (s.clipId == clip.id) R.drawable.ic_stop else R.drawable.ic_play
                    is Player.State.Loading -> if (s.clipId == clip.id) R.drawable.ic_loading else R.drawable.ic_play
                    else -> R.drawable.ic_play
                }
            )
        }
    }

    private fun refreshPlayIcons() {
        if (::adapter.isInitialized) adapter.notifyDataSetChanged()
    }

    override fun onResume() {
        super.onResume()
        Player.setListener { activity?.runOnUiThread { if (isResumed) refreshPlayIcons() } }
    }

    override fun onPause() {
        Player.setListener(null)
        Player.stop() // l'aperçu n'a pas vocation à continuer en arrière-plan
        super.onPause()
    }
}
