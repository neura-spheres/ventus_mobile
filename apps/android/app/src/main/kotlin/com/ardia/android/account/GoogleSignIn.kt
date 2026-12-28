package com.ardia.android.account

import com.ardia.android.chatgpt.ChatGPTLoopback
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONObject

internal data class GoogleAccount(val session: CloudSession, val name: String, val photoUrl: String)

/**
 * Shows the Google sign-in page in the phone's browser and takes its answer. Only the page served
 * here knows [state], and the Host and Origin checks keep other sites from answering in its place.
 */
internal class GoogleSignIn(private val keys: CloudKeys, private val state: String = randomState()) : AutoCloseable {
    private val socket = ServerSocket().apply { bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 8) }
    private val host = "localhost:${socket.localPort}"
    val url = "http://$host/"

    /** Null when the person stopped the sign-in. */
    val answer = CompletableDeferred<GoogleAccount?>()

    init {
        Thread({ while (!socket.isClosed) runCatching { socket.accept().use(::serve) } }, "ventus-sign-in").apply { isDaemon = true }.start()
    }

    override fun close() {
        runCatching { socket.close() }
    }

    private fun serve(client: Socket) {
        client.soTimeout = 10_000
        val request = read(client) ?: return
        val (status, body) = reply(request)
        val bytes = body.toByteArray()
        val head = "HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\n\r\n"
        client.getOutputStream().apply {
            write(head.toByteArray() + bytes)
            flush()
        }
    }

    internal class Incoming(val line: String, val headers: Map<String, String>, val body: String)

    internal fun reply(request: Incoming): Pair<String, String> {
        if (request.headers["host"] != host) return "403 Forbidden" to ""
        if (request.line.startsWith("GET / ")) return "200 OK" to page()
        if (!request.line.startsWith("POST /complete?state=$state ") || request.headers["origin"] != "http://$host") return "403 Forbidden" to ""
        answer.complete(accountOf(request.body))
        return "200 OK" to ""
    }

    private fun accountOf(body: String): GoogleAccount? {
        val reply = parseObject(body)
        val session = CloudSession(reply.optString("uid"), reply.optString("email"), reply.optString("id_token"), reply.optString("refresh_token"), System.currentTimeMillis() + 50 * 60 * 1000)
        if (session.uid.isEmpty() || session.idToken.isEmpty() || session.refreshToken.isEmpty()) return null
        return GoogleAccount(session, reply.optString("display_name"), reply.optString("photo_url"))
    }

    private fun read(client: Socket): Incoming? {
        val input = client.getInputStream()
        val data = ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        fun more(): Boolean {
            val count = input.read(chunk)
            if (count > 0) data.write(chunk, 0, count)
            return count > 0 && data.size() <= LARGEST_REQUEST
        }
        var end: Int
        do {
            if (!more()) return null
            end = data.toString("ISO-8859-1").indexOf("\r\n\r\n")
        } while (end < 0)
        val lines = data.toString("ISO-8859-1").substring(0, end).split("\r\n")
        val headers = lines.drop(1).associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':', "").trim() }
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        if (length !in 0..LARGEST_REQUEST) return null
        while (data.size() < end + 4 + length) if (!more()) return null
        return Incoming(lines[0], headers, String(data.toByteArray(), end + 4, length, Charsets.UTF_8))
    }

    private fun page(): String {
        val config = JSONObject().put("apiKey", keys.apiKey).put("authDomain", keys.authDomain).put("projectId", keys.project).put("appId", keys.appId)
        return PAGE.replace("__CONFIG__", config.toString().replace("<", "\\u003c")).replace("__STATE__", state).replace("__BACK__", ChatGPTLoopback.RETURN_URL)
    }

    companion object {
        private const val LARGEST_REQUEST = 1_000_000

        private fun randomState(): String = ByteArray(24).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }

        private val PAGE = """
            <!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Sign in to Ventus</title><style>
            :root{color-scheme:light dark;--bg:#fafafa;--text:#141417;--muted:#5c5c66;--line:#dcdce2;--card:#fff;--accent:#4f46e5}
            @media(prefers-color-scheme:dark){:root{--bg:#0f0f0f;--text:#e8e8e8;--muted:#9a9aa2;--line:#2e2e2e;--card:#161616;--accent:#6366f1}}
            *{box-sizing:border-box}html,body{height:100%;margin:0}body{display:flex;align-items:center;justify-content:center;background:var(--bg);color:var(--text);font:15px/1.5 system-ui,sans-serif;padding:24px}
            main{width:100%;max-width:340px;text-align:center}h1{font-size:24px;letter-spacing:-.4px;margin:0 0 8px}p{color:var(--muted);margin:0 0 28px}
            button,a{display:flex;align-items:center;justify-content:center;gap:10px;width:100%;min-height:50px;border-radius:12px;font:600 15px system-ui,sans-serif;text-decoration:none}
            button{border:1px solid var(--line);background:var(--card);color:var(--text)}button:disabled{opacity:.6}a{background:var(--accent);color:#fff}[hidden]{display:none}
            </style></head><body><main><h1 id="title">Sign in to Ventus</h1><p id="note">Use your Google account to sync Ventus across your devices.</p>
            <button id="go" disabled><svg width="18" height="18" viewBox="0 0 48 48" aria-hidden="true"><path fill="#EA4335" d="M24 9.5c3.5 0 6.7 1.2 9.2 3.6l6.8-6.8C35.9 2.4 30.5 0 24 0 14.6 0 6.5 5.4 2.6 13.2l8 6.2C12.4 13.7 17.7 9.5 24 9.5z"/><path fill="#4285F4" d="M47 24.6c0-1.6-.2-3.1-.4-4.6H24v9h12.9c-.6 3-2.2 5.5-4.8 7.2l7.7 6C44.4 38 47 32 47 24.600z"/><path fill="#FBBC05" d="M10.500 28.600a14.500 14.500 0 0 1 0-9.200l-8-6.200a24 24 0 0 0 0 21.600l8-6.200z"/><path fill="#34A853" d="M24 48c6.500 0 11.900-2.100 15.900-5.800l-7.700-6c-2.200 1.500-4.900 2.300-8.200 2.300-6.300 0-11.600-4.200-13.500-9.900l-8 6.200C6.500 42.600 14.600 48 24 48z"/></svg>Continue with Google</button>
            <a id="back" href="__BACK__" hidden>Back to Ventus</a></main><script type="module">
            const el=id=>document.getElementById(id),show=(title,note)=>{el('title').textContent=title;el('note').textContent=note};
            try{
              const {initializeApp}=await import('https://www.gstatic.com/firebasejs/10.12.2/firebase-app.js');
              const {getAuth,GoogleAuthProvider,signInWithPopup,signOut}=await import('https://www.gstatic.com/firebasejs/10.12.2/firebase-auth.js');
              const auth=getAuth(initializeApp(__CONFIG__));auth.useDeviceLanguage();
              const google=new GoogleAuthProvider();google.setCustomParameters({prompt:'select_account'});
              el('go').disabled=false;
              el('go').onclick=async()=>{
                el('go').disabled=true;
                try{
                  const {user}=await signInWithPopup(auth,google);
                  const answer={id_token:await user.getIdToken(),refresh_token:user.refreshToken||'',uid:user.uid,email:user.email||'',display_name:user.displayName||'',photo_url:user.photoURL||''};
                  show('Almost done','Going back to Ventus…');
                  const slow=setTimeout(()=>{el('go').hidden=true;el('back').hidden=false;show('Almost done','Tap below to finish in Ventus.')},2500);
                  const sent=await fetch('/complete?state=__STATE__',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(answer)}).finally(()=>clearTimeout(slow));
                  if(!sent.ok)throw 0;
                  await signOut(auth).catch(()=>{});
                  el('go').hidden=true;el('back').hidden=false;show('You’re signed in','You can return to Ventus now.');location.href='__BACK__';
                }catch(e){
                  el('go').disabled=false;el('go').hidden=false;el('back').hidden=true;
                  show('Sign in to Ventus',e&&(e.code==='auth/popup-closed-by-user'||e.code==='auth/cancelled-popup-request')?'Sign-in was canceled. You can try again.':'That didn’t work. Please try again.');
                }
              };
            }catch(e){show('Can’t connect','Check your internet connection, then try again.');el('go').hidden=true;el('back').hidden=false}
            </script></body></html>
        """.trimIndent()
    }
}
