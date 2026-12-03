package org.stypox.dicio.skills.work_clock

import android.content.Context
import android.util.Base64
import org.json.JSONObject

/** What Garble keeps for Paylocity, in the app's own storage. */
class PaylocityStore(context: Context) {
    private val prefs = context.getSharedPreferences("gar_paylocity", Context.MODE_PRIVATE)

    data class Login(val company: String, val username: String, val password: String)

    var login: Login?
        get() {
            val user = prefs.getString("username", null) ?: return null
            val pass = prefs.getString("password", null) ?: return null
            return Login(prefs.getString("company", "").orEmpty(), user, pass)
        }
        set(value) {
            prefs.edit().putString("company", value?.company).putString("username", value?.username)
                .putString("password", value?.password).apply()
        }

    var companyId: String?
        get() = prefs.getString("company_id", null)
        set(value) { prefs.edit().putString("company_id", value).apply() }

    var employeeId: String?
        get() = prefs.getString("employee_id", null)
        set(value) { prefs.edit().putString("employee_id", value).apply() }

    /** The clock-in form's choices as Paylocity last listed them (its raw answer). */
    var costCentersJson: String?
        get() = prefs.getString("cost_centers", null)
        set(value) { prefs.edit().putString("cost_centers", value).apply() }

    val costCenters: List<PaylocityApi.CostCenter>?
        get() = costCentersJson?.let { runCatching { PaylocityApi.parseCostCenters(it) }.getOrNull() }
            ?.takeIf { it.isNotEmpty() }

    /** The cost center ids of the last clock-in Garble sent. */
    var lastClockIn: List<String>
        get() = prefs.getString("last_clock_in", null)?.split(',')?.filter { it.isNotBlank() }.orEmpty()
        set(value) { prefs.edit().putString("last_clock_in", value.joinToString(",")).apply() }

    /** The bearer token the site's own page used, while it is still good. */
    var token: String?
        get() {
            val t = prefs.getString("token", null) ?: return null
            return t.takeIf { System.currentTimeMillis() < prefs.getLong("token_until", 0) }
        }
        set(value) {
            prefs.edit().putString("token", value)
                .putLong("token_until", value?.let { tokenExpiry(it) } ?: 0).apply()
        }

    companion object {
        /** A minute before the JWT's exp, or 30 minutes from now if it has none. */
        fun tokenExpiry(token: String, now: Long = System.currentTimeMillis()): Long {
            val exp = try {
                val payload = token.split('.')[1]
                JSONObject(String(Base64.decode(payload, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)))
                    .optLong("exp", 0)
            } catch (e: Exception) {
                0L
            }
            return if (exp > 0) exp * 1000 - 60_000 else now + 30 * 60_000
        }
    }
}
