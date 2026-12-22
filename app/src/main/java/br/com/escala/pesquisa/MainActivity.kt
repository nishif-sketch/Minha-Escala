package br.com.escala.pesquisa

import android.app.Activity
import android.app.DatePickerDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.view.View
import android.widget.*
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val spreadsheetId = "1AqasrO73p5_R67x2YjUs_ScSJw41l_d4wsAHxNl222s"
    private val sheetGids = listOf("33802641", "0")
    private val executor = Executors.newSingleThreadExecutor()
    private var loading = false
    private lateinit var status: TextView
    private lateinit var refresh: Button
    private lateinit var nameInput: EditText
    private lateinit var startButton: Button
    private lateinit var endButton: Button
    private lateinit var results: LinearLayout
    private var startDate: Date? = null
    private var endDate: Date? = null
    private var employees: List<Employee> = emptyList()
    private var rows: List<List<String>> = emptyList()

    private data class Employee(val name: String, val column: Int)
    private enum class Kind { WORK, OFF, VACATION, OTHER }

    private val blue = Color.rgb(30, 90, 160)
    private val dark = Color.rgb(35, 45, 60)
    private val green = Color.rgb(35, 145, 85)
    private val red = Color.rgb(210, 65, 65)
    private val orange = Color.rgb(225, 145, 35)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
        loadSheet()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(24))
            setBackgroundColor(Color.rgb(242, 246, 252))
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(root)
        setContentView(scroll)

        root.addView(TextView(this).apply {
            text = "MINHA ESCALA"
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(blue)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(12), 0, dp(4))
        }, match())

        root.addView(TextView(this).apply {
            text = "Pesquisa por colaborador e período"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(dark)
            setPadding(0, 0, 0, dp(14))
        }, match())

        refresh = Button(this).apply {
            text = "ATUALIZAR DADOS"
            setOnClickListener { loadSheet() }
        }
        root.addView(refresh, match())

        status = TextView(this).apply {
            text = "Conectando à planilha..."
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(dark)
            setPadding(0, dp(8), 0, dp(12))
        }
        root.addView(status, match())

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.WHITE, Color.rgb(205, 218, 235), 1, 12)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        panel.addView(label("NOME DO COLABORADOR"))
        nameInput = EditText(this).apply {
            hint = "Digite o nome ou parte do nome"
            textSize = 15f
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
        }
        panel.addView(nameInput, match())

        panel.addView(label("PERÍODO"))
        val dateRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        startButton = Button(this).apply {
            text = "DATA INICIAL"
            textSize = 11f
            setOnClickListener { chooseDate(true) }
        }
        endButton = Button(this).apply {
            text = "DATA FINAL"
            textSize = 11f
            setOnClickListener { chooseDate(false) }
        }
        dateRow.addView(startButton, LinearLayout.LayoutParams(0, dp(52), 1f).apply { setMargins(0, 0, dp(4), 0) })
        dateRow.addView(endButton, LinearLayout.LayoutParams(0, dp(52), 1f).apply { setMargins(dp(4), 0, 0, 0) })
        panel.addView(dateRow, match())

        val actionRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actionRow.addView(Button(this).apply {
            text = "PESQUISAR"
            setTextColor(Color.WHITE)
            background = rounded(blue, blue, 1, 8)
            setOnClickListener { search() }
        }, LinearLayout.LayoutParams(0, dp(50), 1f).apply { setMargins(0, dp(8), dp(4), 0) })
        actionRow.addView(Button(this).apply {
            text = "LIMPAR"
            setOnClickListener { clearSearch() }
        }, LinearLayout.LayoutParams(0, dp(50), 1f).apply { setMargins(dp(4), dp(8), 0, 0) })
        panel.addView(actionRow, match())
        root.addView(panel, match())

        results = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(8))
        }
        root.addView(results, match())
        root.addView(TextView(this).apply {
            text = "🟢 Trabalhando   🔴 Folga   🟠 Férias"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(dark)
            setPadding(0, dp(8), 0, dp(12))
        }, match())
    }

    private fun label(value: String) = TextView(this).apply {
        text = value
        textSize = 12f
        setTextColor(dark)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(12), 0, dp(4))
    }

    private fun loadSheet() {
        if (loading) return
        loading = true
        status.text = "Atualizando informações..."
        refresh.isEnabled = false
        executor.execute {
            try {
                val csv = downloadCsv()
                val parsed = parseCsv(csv)
                if (parsed.size < 3) error("A planilha não possui linhas suficientes.")
                val newEmployees = parsed[1].drop(1).mapIndexedNotNull { index, value ->
                    value.trim().takeIf { it.isNotBlank() }?.let { Employee(it, index + 1) }
                }
                val newRows = parsed.drop(2).filter { it.isNotEmpty() && parseDate(it[0]) != null }
                if (newEmployees.isEmpty()) error("Não encontrei os nomes na segunda linha.")
                if (newRows.isEmpty()) error("Não encontrei datas válidas na primeira coluna.")
                employees = newEmployees
                rows = newRows
                runOnUiThread {
                    status.text = "Dados atualizados • ${employees.size} colaboradores • ${newRows.size} datas"
                    refresh.isEnabled = true
                    loading = false
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Falha ao atualizar: ${e.message ?: "verifique o compartilhamento da planilha"}"
                    refresh.isEnabled = true
                    loading = false
                }
            }
        }
    }

    private fun downloadCsv(): String {
        val errors = mutableListOf<String>()
        for (gid in sheetGids) {
            val addresses = listOf(
                "https://docs.google.com/spreadsheets/d/$spreadsheetId/export?format=csv&gid=$gid",
                "https://docs.google.com/spreadsheets/d/$spreadsheetId/gviz/tq?tqx=out:csv&gid=$gid"
            )
            for (address in addresses) {
                var connection: HttpURLConnection? = null
                try {
                    connection = URL(address).openConnection() as HttpURLConnection
                    connection.connectTimeout = 20000
                    connection.readTimeout = 25000
                    connection.instanceFollowRedirects = true
                    connection.setRequestProperty("User-Agent", "Mozilla/5.0")
                    val code = connection.responseCode
                    if (code !in 200..299) {
                        errors.add("HTTP $code na aba $gid")
                        continue
                    }
                    val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    if (body.isNotBlank() && !body.contains("<html", true)) return body
                } catch (e: Exception) {
                    errors.add(e.message ?: "erro de conexão")
                } finally {
                    connection?.disconnect()
                }
            }
        }
        error("Não foi possível acessar a planilha. ${errors.distinct().joinToString("; ")}. Confira o acesso como 'qualquer pessoa com o link — leitor'.")
    }

    private fun search() {
        results.removeAllViews()
        val query = normalize(nameInput.text.toString())
        val from = startDate
        val until = endDate
        if (query.isBlank() && from == null && until == null) {
            message("Digite um nome ou selecione ao menos uma data.")
            return
        }
        if (from != null && until != null && from.after(until)) {
            message("A data inicial não pode ser posterior à data final.")
            return
        }
        val selected = employees.filter { query.isBlank() || normalize(it.name).contains(query) }
        if (selected.isEmpty()) {
            message("Nenhum colaborador encontrado com esse nome.")
            return
        }
        var count = 0
        rows.forEach { row ->
            val date = parseDate(row.firstOrNull().orEmpty()) ?: return@forEach
            if (from != null && beforeDay(date, from)) return@forEach
            if (until != null && afterDay(date, until)) return@forEach
            val dayEntries = selected.map { it to row.getOrNull(it.column).orEmpty().trim() }
            if (dayEntries.isEmpty()) return@forEach
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(Color.WHITE, Color.rgb(210, 220, 235), 1, 10)
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            card.addView(TextView(this).apply {
                text = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(date)
                textSize = 16f
                setTextColor(blue)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, 0, 0, dp(5))
            })
            dayEntries.forEach { (employee, raw) ->
                val kind = classify(raw)
                val description = when (kind) {
                    Kind.WORK -> raw.ifBlank { "Trabalhando" }
                    Kind.OFF -> "Folga"
                    Kind.VACATION -> "Férias"
                    Kind.OTHER -> raw.ifBlank { "Sem informação" }
                }
                val color = when (kind) {
                    Kind.WORK -> green
                    Kind.OFF -> red
                    Kind.VACATION -> orange
                    Kind.OTHER -> dark
                }
                card.addView(TextView(this).apply {
                    text = "${employee.name}  •  $description"
                    textSize = 14f
                    setTextColor(color)
                    setPadding(0, dp(3), 0, dp(3))
                })
                count++
            }
            results.addView(card, match().apply { setMargins(0, 0, 0, dp(8)) })
        }
        if (count == 0) message("Nenhum resultado encontrado no período.")
        else message("$count registro(s) encontrado(s).")
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(nameInput.windowToken, 0)
    }

    private fun clearSearch() {
        nameInput.text.clear()
        startDate = null
        endDate = null
        startButton.text = "DATA INICIAL"
        endButton.text = "DATA FINAL"
        results.removeAllViews()
        nameInput.clearFocus()
    }

    private fun chooseDate(isStart: Boolean) {
        val current = (if (isStart) startDate else endDate)?.let {
            Calendar.getInstance().apply { time = it }
        } ?: Calendar.getInstance()
        DatePickerDialog(this, { _, year, month, day ->
            val chosen = Calendar.getInstance().apply {
                set(year, month, day, 0, 0, 0)
                set(Calendar.MILLISECOND, 0)
            }.time
            if (isStart) {
                startDate = chosen
                startButton.text = formatDate(chosen)
            } else {
                endDate = chosen
                endButton.text = formatDate(chosen)
            }
        }, current.get(Calendar.YEAR), current.get(Calendar.MONTH), current.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun classify(value: String): Kind {
        val v = normalize(value).replace(" ", "")
        return when {
            v.contains("ferias") || v == "laranja" || v == "vacation" -> Kind.VACATION
            v == "f" || v == "folga" || v == "vermelho" || v == "red" || v == "dayoff" -> Kind.OFF
            v.isBlank() -> Kind.OTHER
            v.contains(":") || v in listOf("trabalhando", "trabalho", "verde", "working") ||
                v.startsWith("t1") || v.startsWith("t2") || v.startsWith("t3") -> Kind.WORK
            else -> Kind.OTHER
        }
    }

    private fun message(value: String) {
        results.addView(TextView(this).apply {
            text = value
            textSize = 13f
            setTextColor(dark)
            setPadding(dp(4), dp(8), dp(4), dp(8))
        })
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "").replace(Regex("\\s+"), " ")

    private fun parseDate(value: String): Date? {
        val cleaned = value.trim().removePrefix("\uFEFF")
        val formats = listOf("dd/MM/yyyy", "dd/MM/yy", "yyyy-MM-dd", "dd-MM-yyyy", "M/d/yyyy", "M/d/yy")
        for (format in formats) try {
            return SimpleDateFormat(format, Locale.getDefault()).apply { isLenient = false }.parse(cleaned)
        } catch (_: Exception) { }
        return null
    }

    private fun formatDate(date: Date) = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(date)
    private fun beforeDay(a: Date, b: Date): Boolean = dayValue(a) < dayValue(b)
    private fun afterDay(a: Date, b: Date): Boolean = dayValue(a) > dayValue(b)
    private fun dayValue(date: Date): Long = Calendar.getInstance().apply { time = date }.let {
        it.get(Calendar.YEAR) * 10000L + (it.get(Calendar.MONTH) + 1) * 100L + it.get(Calendar.DAY_OF_MONTH)
    }

    private fun parseCsv(csv: String): List<List<String>> {
        val output = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < csv.length) {
            val ch = csv[i]
            when {
                ch == '"' && quoted && i + 1 < csv.length && csv[i + 1] == '"' -> { field.append('"'); i++ }
                ch == '"' -> quoted = !quoted
                ch == ',' && !quoted -> { row.add(field.toString()); field.setLength(0) }
                (ch == '\n' || ch == '\r') && !quoted -> {
                    row.add(field.toString()); field.setLength(0)
                    if (row.any { it.isNotBlank() }) output.add(row.toList())
                    row = mutableListOf()
                    if (ch == '\r' && i + 1 < csv.length && csv[i + 1] == '\n') i++
                }
                else -> field.append(ch)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            if (row.any { it.isNotBlank() }) output.add(row)
        }
        return output
    }

    private fun rounded(fill: Int, stroke: Int, width: Int, radius: Int) =
        GradientDrawable().apply {
            setColor(fill)
            setCornerRadius(dp(radius).toFloat())
            setStroke(dp(width), stroke)
        }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun match() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
}
