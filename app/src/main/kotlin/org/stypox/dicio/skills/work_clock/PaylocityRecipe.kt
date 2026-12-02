package org.stypox.dicio.skills.work_clock

import android.net.Uri
import org.json.JSONObject
import org.stypox.dicio.gar.web.WebRecipe

/**
 * Opens Paylocity's home page and lets the site sign itself in with the WebView's cookies. Done
 * once the page calls Paylocity's API: its bearer token and the company and employee ids are
 * taken from those requests. When the sign-in form shows up off screen, Garble fills in the
 * login it saved the time the user signed in on screen; anything else (a security question, an
 * unknown device check) is shown to the user.
 */
class PaylocityRecipe(private val store: PaylocityStore) : WebRecipe {
    override val startUrl = "https://go.paylocity.com/"

    @Volatile private var token: String? = null
    @Volatile private var filled = false
    @Volatile private var wantsUser = false

    override fun reset() {
        token = null
        filled = false
        wantsUser = false
    }

    override fun isDone() = token != null && store.companyId != null && store.employeeId != null

    override fun needsUser() = wantsUser

    override fun onRequest(url: String, headers: Map<String, String>) {
        if (!url.startsWith(API_PREFIX)) return
        IDS.find(url)?.let { m ->
            store.companyId = m.groupValues[1]
            store.employeeId = m.groupValues[2]
        }
        val auth = headers.entries.firstOrNull { it.key.equals("Authorization", true) }?.value
        if (auth != null && auth.startsWith("Bearer ", true)) {
            val t = auth.substring(7).trim()
            store.token = t
            token = t
        }
    }

    override fun scriptFor(url: String, interactive: Boolean): String? {
        if (Uri.parse(url).host != "access.paylocity.com") return null
        val login = store.login
        return if (interactive) {
            captureScript(login)
        } else {
            quietScript(login.takeIf { !filled })
        }
    }

    override fun onMessage(key: String, value: String) {
        when (key) {
            "login" -> {
                val o = JSONObject(value)
                val user = o.optString("u")
                val pass = o.optString("p")
                if (user.isNotEmpty() && pass.isNotEmpty())
                    store.login = PaylocityStore.Login(o.optString("c"), user, pass)
            }
            "filled" -> filled = true
            "user" -> wantsUser = true
        }
    }

    companion object {
        const val API_PREFIX = "https://go.paylocity.com/api-gw"
        private val IDS = Regex("/companies/([^/?]+)/employees/([^/?]+)")

        private fun q(s: String?) = JSONObject.quote(s.orEmpty())

        /** Shared by both scripts: finds the login form and fills it in. */
        private val HELPERS = """
            function f(n){var e=document.querySelector('input[name="'+n+'"],input[id="'+n+'"]');return e;}
            function set(e,v){if(!e||!v)return;var d=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value');
              d.set.call(e,v);e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));}
            function remember(){var boxes=document.querySelectorAll('input[type=checkbox]');
              for(var i=0;i<boxes.length;i++){var b=boxes[i];var t=((b.labels&&b.labels[0]&&b.labels[0].innerText)||b.name||b.id||'').toLowerCase();
              if(/remember|trust|device/.test(t)&&!b.checked)b.click();}}
        """.trimIndent()

        /** On screen: fills in what Garble has, and saves what the user typed when they submit. */
        fun captureScript(login: PaylocityStore.Login?) = """
            (function(){ if(window.__garCapture)return; window.__garCapture=1;
            $HELPERS
            var pw=document.querySelector('input[type=password]');
            if(pw&&!pw.value){set(f('CompanyId'),${q(login?.company)});set(f('Username'),${q(login?.username)});set(pw,${q(login?.password)});}
            if(pw)remember();
            function grab(){var p=document.querySelector('input[type=password]');if(!p||!p.value)return;
              var c=f('CompanyId'),u=f('Username');
              GarWeb.post('login',JSON.stringify({c:c?c.value:'',u:u?u.value:'',p:p.value}));}
            document.addEventListener('submit',grab,true);
            document.addEventListener('click',function(e){if(e.target.closest&&e.target.closest('button,input[type=submit]'))grab();},true);
            document.addEventListener('keydown',function(e){if(e.key==='Enter')grab();},true);
            })();
        """.trimIndent()

        /** Off screen: signs in once with the saved login; any other page needs the user. */
        fun quietScript(login: PaylocityStore.Login?) = """
            (function(){
            $HELPERS
            function go(){
              var pw=document.querySelector('input[type=password]');
              if(!pw){GarWeb.post('user','page');return;}
              ${if (login == null) "GarWeb.post('user','no login');return;" else ""}
              set(f('CompanyId'),${q(login?.company)});set(f('Username'),${q(login?.username)});set(pw,${q(login?.password)});
              remember();
              GarWeb.post('filled','1');
              var form=pw.form;
              var btn=(form||document).querySelector('button[type=submit],input[type=submit],button:not([type])');
              if(btn)btn.click();else if(form)form.submit();
            }
            setTimeout(go,1500);
            })();
        """.trimIndent()
    }
}
