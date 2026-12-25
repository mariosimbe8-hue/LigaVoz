package mz.ligavoz

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.speech.RecognizerIntent
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.text.Normalizer
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var estado: TextView
    private val PEDIDO_VOZ = 10
    private val PEDIDO_PERMISSOES = 11

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val caixa = LinearLayout(this)
        caixa.orientation = LinearLayout.VERTICAL
        caixa.gravity = Gravity.CENTER
        caixa.setPadding(48, 48, 48, 48)
        caixa.setBackgroundColor(Color.WHITE)

        estado = TextView(this)
        estado.textSize = 20f
        estado.gravity = Gravity.CENTER
        estado.text = "Toca no botão e diz, por exemplo: liga para Salvador pelo SIM 2"

        val botao = Button(this)
        botao.text = "Falar"
        botao.textSize = 24f
        botao.setOnClickListener { ouvir() }

        caixa.addView(estado)
        caixa.addView(botao)
        setContentView(caixa)
        pedirPermissoes()
    }

    private fun pedirPermissoes() {
        val lista = arrayOf(
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_PHONE_STATE
        )
        if (lista.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            requestPermissions(lista, PEDIDO_PERMISSOES)
        }
    }

    private fun ouvir() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-PT")
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Diz: liga para...")
        try {
            startActivityForResult(i, PEDIDO_VOZ)
        } catch (e: Exception) {
            Toast.makeText(this, "Este telefone não tem reconhecimento de voz", Toast.LENGTH_LONG).show()
        }
    }

    override fun onActivityResult(codigo: Int, resultado: Int, dados: Intent?) {
        super.onActivityResult(codigo, resultado, dados)
        if (codigo == PEDIDO_VOZ && resultado == RESULT_OK) {
            val frase = dados?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (frase != null) tratar(frase)
        }
    }

    private fun limpar(t: String): String {
        val s = Normalizer.normalize(t.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return s.replace(Regex("\\p{M}"), "").replace(Regex("[^a-z0-9 ]"), " ").replace(Regex(" +"), " ").trim()
    }

    private fun tratar(frase: String) {
        val f = limpar(frase)
        estado.text = "Ouvi: " + frase

        var indiceSim = -1
        var operadora = ""
        if (Regex("sim (1|um|uma)").containsMatchIn(f)) indiceSim = 0
        if (Regex("sim (2|dois|duas)").containsMatchIn(f)) indiceSim = 1
        if (f.contains("vodacom")) operadora = "vodacom"
        if (f.contains("movitel")) operadora = "movitel"
        if (f.contains("tmcel")) operadora = "tmcel"

        var nome = f
        val tirar = listOf(
            "liga para", "ligar para", "liga", "ligar", "telefona para", "chama",
            "sim 1", "sim um", "sim 2", "sim dois", "vodacom", "movitel", "tmcel",
            "usando", "utilizando", "com", "pelo", "pela", "no", "na", "o", "a", "para"
        )
        for (p in tirar) nome = nome.replace(Regex("\\b" + Regex.escape(p) + "\\b"), " ")
        nome = nome.replace(Regex(" +"), " ").trim()

        if (nome.isEmpty()) {
            estado.text = "Não percebi o nome. Tenta outra vez."
            return
        }
        val numero = procurarNumero(nome)
        if (numero == null) {
            estado.text = "Não encontrei nenhum contacto com o nome: " + nome
            return
        }
        ligar(numero.first, numero.second, indiceSim, operadora)
    }

    private fun procurarNumero(nome: String): Pair<String, String>? {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            pedirPermissoes()
            return null
        }
        var melhor: Pair<String, String>? = null
        var pontos = 0
        val c = contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ), null, null, null
        )
        c?.use {
            while (it.moveToNext()) {
                val n = it.getString(0) ?: continue
                val num = it.getString(1) ?: continue
                val ln = limpar(n)
                var p = 0
                if (ln == nome) p = 100
                else if (ln.contains(nome)) p = 50 + nome.length
                else if (nome.split(" ").all { w -> ln.contains(w) }) p = 20
                if (p > pontos) {
                    pontos = p
                    melhor = Pair(n, num)
                }
            }
        }
        return melhor
    }

    private fun ligar(nome: String, numero: String, indiceSim: Int, operadora: String) {
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            pedirPermissoes()
            estado.text = "Dá as permissões e tenta outra vez."
            return
        }
        val tm = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        val contas: List<PhoneAccountHandle> = tm.callCapablePhoneAccounts
        var escolhida: PhoneAccountHandle? = null

        if (operadora.isNotEmpty()) {
            for (h in contas) {
                val rotulo = limpar(tm.getPhoneAccount(h)?.label?.toString() ?: "")
                if (rotulo.contains(operadora)) escolhida = h
            }
        }
        if (escolhida == null && indiceSim >= 0 && indiceSim < contas.size) {
            escolhida = contas[indiceSim]
        }

        val extras = Bundle()
        if (escolhida != null) {
            extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, escolhida)
        }
        estado.text = "A ligar para " + nome
        try {
            tm.placeCall(Uri.fromParts("tel", numero, null), extras)
        } catch (e: SecurityException) {
            estado.text = "Sem permissão para ligar."
        }
    }
}
