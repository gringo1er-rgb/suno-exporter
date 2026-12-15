package fr.delaguila.sunoexporter

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class AccountFragment : Fragment() {

    private lateinit var statusText: TextView
    private lateinit var btnLogin: Button
    private lateinit var btnLogout: Button
    private lateinit var detailText: TextView
    private lateinit var cookieInput: android.widget.EditText
    private lateinit var btnSaveCookie: Button
    private lateinit var namePatternSpinner: android.widget.Spinner
    private lateinit var folderCurrent: TextView
    private lateinit var btnChooseFolder: Button
    private lateinit var btnResetFolder: Button

    private val patternValues = listOf("title_artist", "title", "artist_title")

    private val loginLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh() }

    private val pickTree =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                runCatching { requireContext().contentResolver.takePersistableUriPermission(uri, flags) }
                Prefs.setExportTreeUri(requireContext(), uri.toString())
                updateFolderLabel()
                Toast.makeText(requireContext(),
                    getString(R.string.folder_changed, Store.folderLabel(requireContext())),
                    Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View =
        inflater.inflate(R.layout.fragment_account, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        statusText = view.findViewById(R.id.account_status)
        detailText = view.findViewById(R.id.account_detail)
        btnLogin = view.findViewById(R.id.btn_login)
        btnLogout = view.findViewById(R.id.btn_logout)
        cookieInput = view.findViewById(R.id.cookie_input)
        btnSaveCookie = view.findViewById(R.id.btn_save_cookie)
        namePatternSpinner = view.findViewById(R.id.spinner_name_pattern)

        namePatternSpinner.adapter = android.widget.ArrayAdapter(
            requireContext(), android.R.layout.simple_spinner_dropdown_item,
            resources.getStringArray(R.array.name_pattern_options)
        )
        namePatternSpinner.setSelection(patternValues.indexOf(Prefs.filenamePattern(requireContext())).coerceAtLeast(0))
        namePatternSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                Prefs.setFilenamePattern(requireContext(), patternValues[pos])
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        folderCurrent = view.findViewById(R.id.folder_current)
        btnChooseFolder = view.findViewById(R.id.btn_choose_folder)
        btnResetFolder = view.findViewById(R.id.btn_reset_folder)
        val checkDelete = view.findViewById<android.widget.CheckBox>(R.id.check_delete_sources)
        checkDelete.isChecked = Prefs.deleteSourcesAfterConvert(requireContext())
        checkDelete.setOnCheckedChangeListener { _, checked ->
            Prefs.setDeleteSourcesAfterConvert(requireContext(), checked)
        }
        updateFolderLabel()
        btnChooseFolder.setOnClickListener { pickTree.launch(null) }
        btnResetFolder.setOnClickListener {
            Prefs.exportTreeUri(requireContext())?.let { s ->
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                runCatching { requireContext().contentResolver.releasePersistableUriPermission(android.net.Uri.parse(s), flags) }
            }
            Prefs.setExportTreeUri(requireContext(), null)
            updateFolderLabel()
            Toast.makeText(requireContext(),
                getString(R.string.folder_changed, Store.folderLabel(requireContext())),
                Toast.LENGTH_SHORT).show()
        }
        btnSaveCookie.setOnClickListener {
            var text = cookieInput.text.toString().trim()
            if (text.contains("__session=")) {
                text = parseSessionCookie(text) ?: text
            }
            if (ClerkAuth.decodeJwt(text) != null) {
                Prefs.setSessionCookie(requireContext(), text)
                ClerkAuth.invalidate()
                cookieInput.setText("")
                Toast.makeText(requireContext(), R.string.cookie_saved, Toast.LENGTH_SHORT).show()
                refresh()
            } else {
                Toast.makeText(requireContext(), R.string.cookie_invalid, Toast.LENGTH_LONG).show()
            }
        }

        btnLogin.setOnClickListener {
            loginLauncher.launch(Intent(requireContext(), LoginActivity::class.java))
        }
        btnLogout.setOnClickListener {
            Prefs.setSessionCookie(requireContext(), null)
            ClerkAuth.invalidate()
            val cm = CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
            refresh()
        }
        refresh()
    }

    private fun updateFolderLabel() {
        folderCurrent.text = getString(R.string.export_folder_current, Store.folderLabel(requireContext()))
    }

    private fun refresh() {
        val session = requireContext().sessionCookie()
        if (session == null) {
            statusText.text = getString(R.string.status_disconnected)
            btnLogout.visibility = View.GONE
            detailText.text = getString(R.string.login_hint) + "\n\n" + getString(R.string.email_password_hint)
        } else {
            statusText.text = getString(R.string.status_connected)
            btnLogout.visibility = View.VISIBLE
            val claims = ClerkAuth.decodeJwt(session)
            val exp = claims?.exp ?: 0
            val remainingDays = if (exp > 0) ((exp - System.currentTimeMillis() / 1000) / 86400).coerceAtLeast(0) else -1
            detailText.text = if (remainingDays >= 0)
                getString(R.string.session_valid_days, remainingDays)
            else getString(R.string.session_unknown)
            // Verify the token actually works against the API.
            lifecycleScope.launch {
                try {
                    val api = SunoApi(requireContext())
                    val ws = api.workspaces()
                    if (isAdded) detailText.text =
                        getString(R.string.api_ok, ws.size)
                } catch (e: Exception) {
                    if (isAdded) detailText.text = getString(R.string.api_ko, e.message ?: "?")
                }
            }
        }
    }
}
