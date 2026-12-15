package fr.delaguila.sunoexporter

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class AccountFragment : Fragment() {

    private lateinit var statusText: TextView
    private lateinit var btnLogin: Button
    private lateinit var btnLogout: Button
    private lateinit var detailText: TextView

    private val loginLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh() }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View =
        inflater.inflate(R.layout.fragment_account, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        statusText = view.findViewById(R.id.account_status)
        detailText = view.findViewById(R.id.account_detail)
        btnLogin = view.findViewById(R.id.btn_login)
        btnLogout = view.findViewById(R.id.btn_logout)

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

    private fun refresh() {
        val session = requireContext().sessionCookie()
        if (session == null) {
            statusText.text = getString(R.string.status_disconnected)
            btnLogout.visibility = View.GONE
            detailText.text = getString(R.string.login_hint)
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
