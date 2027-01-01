package com.example.va.agent

/**
 * Turns a raw user or speech prompt into ordered device clauses.
 * App names stay separate from follow-up work such as search, find, or calculate.
 */
object InstructionParser {

    fun parse(raw: String, knownApps: List<String> = emptyList()): ParsedInstruction {
        val original = raw.trim()
        val normalized = normalize(original)
        if (normalized.isEmpty()) {
            return ParsedInstruction(original, normalized, emptyList())
        }
        val labels = (knownApps + DEFAULT_APPS).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val clauses = splitClauses(normalized).flatMap { parseClause(it, labels) }
        return ParsedInstruction(original, normalized, mergeOpenFind(clauses))
    }

    fun normalize(raw: String): String {
        var text = raw.trim()
            .replace('\u2019', '\'')
            .replace('\u2018', '\'')
            .replace('\u201C', '"')
            .replace('\u201D', '"')
            .replace(Regex("\\s+"), " ")
        PHRASE_FIXES.forEach { (pattern, replacement) ->
            text = pattern.replace(text, replacement)
        }
        return text.trim().trimEnd('.', '!', '?')
    }

    fun cleanAppName(raw: String?, knownApps: List<String> = emptyList()): String? {
        val text = normalize(raw.orEmpty())
        if (text.isEmpty()) return null
        val stripped = OPEN_PREFIX.replace(text, "").trim().ifBlank { text }
        val labels = (knownApps + DEFAULT_APPS).distinct()
        settingTarget(stripped)?.let { return "Settings" }
        extractLeadingApp(stripped, labels)?.first?.let { return canonicalAppName(it) }
        val first = stripped.split(CLAUSE_STOP).first().trim()
        return first.takeIf { it.isNotBlank() }?.let { canonicalAppName(it) }
    }

    fun canonicalAppName(name: String): String {
        val key = compact(name)
        APP_CANONICAL[key]?.let { return it }
        return name.trim().split(Regex("\\s+")).joinToString(" ") { part ->
            part.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase() else ch.toString() }
        }
    }

    fun settingQueries(setting: String): List<String> {
        val key = compact(setting)
        return SETTING_QUERIES[key] ?: listOf(canonicalSetting(setting))
    }

    fun settingParents(setting: String): List<String> {
        val key = compact(setting)
        return SETTING_PARENTS[key].orEmpty()
    }

    fun calculatorKeys(expression: String): List<String> {
        val keys = mutableListOf<String>()
        expression.filter { !it.isWhitespace() }.forEach { ch ->
            when (ch) {
                in '0'..'9', '.' -> keys += ch.toString()
                '+' -> keys += "+"
                '-', '−' -> keys += "-"
                '*', 'x', 'X', '×' -> keys += "*"
                '/', '÷' -> keys += "/"
                '=' -> keys += "="
            }
        }
        if (keys.isNotEmpty() && keys.last() != "=") keys += "="
        return keys
    }

    fun keyQueries(key: String): List<String> = when (key) {
        "+" -> listOf("+", "plus", "add")
        "-" -> listOf("-", "−", "minus", "subtract")
        "*" -> listOf("multiply", "×", "times")
        "/" -> listOf("÷", "/", "divide")
        "=" -> listOf("equals", "equal", "=")
        "." -> listOf(".", "point", "decimal", "dot")
        else -> listOf(key)
    }

    private fun parseClause(text: String, labels: List<String>): List<CommandClause> {
        val clause = text.trim().trimEnd('.', '!', '?')
        if (clause.isEmpty()) return emptyList()
        parseHome(clause)?.let { return listOf(it) }
        parseBack(clause)?.let { return listOf(it) }
        parseInfo(clause)?.let { return listOf(it) }
        parseScreen(clause)?.let { return listOf(it) }
        parseScroll(clause)?.let { return listOf(it) }
        parseClose(clause, labels)?.let { return listOf(it) }
        parseSearch(clause, labels)?.let { return it }
        parseCalculate(clause)?.let { return listOf(it) }
        parseFind(clause)?.let { return listOf(it) }
        parseOpen(clause, labels)?.let { return it }
        parseBareSetting(clause)?.let { return it }
        return listOf(CommandClause.Unknown(clause))
    }

    private fun parseHome(text: String): CommandClause? =
        if (HOME.matches(text)) CommandClause.Home else null

    private fun parseBack(text: String): CommandClause? =
        if (BACK.matches(text)) CommandClause.Back else null

    private fun parseInfo(text: String): CommandClause? =
        if (INFO.containsMatchIn(text) && text.length < 40) CommandClause.DeviceInfo else null

    private fun parseScreen(text: String): CommandClause? =
        if (SCREEN.containsMatchIn(text)) CommandClause.ReadScreen else null

    private fun parseScroll(text: String): CommandClause? {
        val match = SCROLL.find(text) ?: return null
        return CommandClause.Scroll(match.groupValues[1].lowercase())
    }

    private fun parseClose(text: String, labels: List<String>): CommandClause? {
        val match = CLOSE.find(text) ?: return null
        val target = match.groupValues[1].trim()
        val app = target.takeIf { it.isNotBlank() }?.let { extractLeadingApp(it, labels)?.first ?: it }
        return CommandClause.CloseApp(app?.let { canonicalAppName(it) })
    }

    private fun parseSearch(text: String, labels: List<String>): List<CommandClause>? {
        OPEN_SEARCH.find(text)?.let { match ->
            val app = canonicalAppName(extractLeadingApp(match.groupValues[1], labels)?.first ?: match.groupValues[1])
            val query = match.groupValues[2].trim()
            if (query.isNotBlank()) {
                return listOf(CommandClause.OpenApp(app), CommandClause.Search(app, query))
            }
        }
        SEARCH_IN_APP.find(text)?.let { match ->
            val query = match.groupValues[1].trim()
            val app = canonicalAppName(extractLeadingApp(match.groupValues[2], labels)?.first ?: match.groupValues[2])
            if (query.isNotBlank()) {
                return listOf(CommandClause.OpenApp(app), CommandClause.Search(app, query))
            }
        }
        SEARCH_ONLY.find(text)?.let { match ->
            val query = match.groupValues[1].trim()
            if (query.isNotBlank()) return listOf(CommandClause.Search(null, query))
        }
        return null
    }

    private fun parseCalculate(text: String): CommandClause.Calculate? {
        CALCULATE.find(text)?.let { match ->
            val expression = normalizeMath(match.groupValues[1])
            if (expression.any { it.isDigit() }) return CommandClause.Calculate(expression)
        }
        if (looksLikeMath(text)) {
            return CommandClause.Calculate(normalizeMath(text))
        }
        return null
    }

    private fun parseFind(text: String): CommandClause.FindOnScreen? {
        val match = FIND.find(text) ?: return null
        val query = match.groupValues[1].trim()
        if (query.isBlank()) return null
        settingTarget(query)?.let { return CommandClause.FindOnScreen(canonicalSetting(it)) }
        return CommandClause.FindOnScreen(query.replaceFirstChar { it.titlecase() })
    }

    private fun parseOpen(text: String, labels: List<String>): List<CommandClause>? {
        val match = OPEN.find(text) ?: return null
        var rest = match.groupValues[1].trim().trimEnd('.', '!', '?')
        if (rest.isBlank()) return null
        rest = rest.replace(Regex("^(the|my)\\s+", RegexOption.IGNORE_CASE), "")

        parseOpenSetting(rest)?.let { return it }

        val extracted = extractLeadingApp(rest, labels)
        val app = canonicalAppName(extracted?.first ?: rest.substringBefore(" and ").trim())
        val leftover = extracted?.second.orEmpty().ifBlank {
            rest.removePrefix(extracted?.first ?: "").trim()
        }
        val clauses = mutableListOf<CommandClause>(CommandClause.OpenApp(app))
        if (leftover.isNotBlank()) {
            val follow = leftover.replace(Regex("^(and|then)\\s+", RegexOption.IGNORE_CASE), "")
            parseSearch(follow, labels)?.let { searchClauses ->
                clauses += searchClauses.filterNot { it is CommandClause.OpenApp }
                return clauses
            }
            parseCalculate(follow)?.let {
                clauses += it
                return clauses
            }
            if (looksLikeMath(follow)) {
                clauses += CommandClause.Calculate(normalizeMath(follow))
                return clauses
            }
            parseFind(follow)?.let {
                clauses += it
                return clauses
            }
            if (follow.startsWith("search", ignoreCase = true) || follow.startsWith("find", ignoreCase = true) ||
                follow.startsWith("calculate", ignoreCase = true)
            ) {
                clauses += parseClause(follow, labels)
            }
        }
        return clauses
    }

    private fun parseOpenSetting(rest: String): List<CommandClause>? {
        val withSettings = SETTING_PAGE.find(rest)
        val target = when {
            withSettings != null -> withSettings.groupValues[1]
            compact(rest) in SETTING_KEYS -> rest
            else -> null
        } ?: return null
        val setting = settingTarget(target) ?: return null
        return listOf(
            CommandClause.OpenApp("Settings"),
            CommandClause.FindOnScreen(canonicalSetting(setting)),
        )
    }

    private fun parseBareSetting(text: String): List<CommandClause>? {
        val setting = settingTarget(text) ?: return null
        if (text.contains(' ')) return null
        return listOf(
            CommandClause.OpenApp("Settings"),
            CommandClause.FindOnScreen(canonicalSetting(setting)),
        )
    }

    private fun extractLeadingApp(text: String, labels: List<String>): Pair<String, String>? {
        val haystack = text.trim()
        if (haystack.isEmpty()) return null
        val candidates = (labels + DEFAULT_APPS + APP_CANONICAL.values)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { compact(it) }
            .sortedByDescending { it.length }
        for (label in candidates) {
            val pattern = Regex("^${Regex.escape(label)}(?:\\b|$)", RegexOption.IGNORE_CASE)
            val match = pattern.find(haystack) ?: continue
            val leftover = haystack.substring(match.range.last + 1).trim()
            return label to leftover
        }
        val words = haystack.split(Regex("\\s+"))
        val first = words.first()
        APP_CANONICAL[compact(first)]?.let { canonical ->
            return canonical to words.drop(1).joinToString(" ")
        }
        return null
    }

    private fun splitClauses(text: String): List<String> {
        val rough = SPLIT_HARD.split(text).map { it.trim() }.filter { it.isNotEmpty() }
        return rough.flatMap { part ->
            SPLIT_AND.split(part).map { it.trim() }.filter { it.isNotEmpty() }
        }
    }

    private fun mergeOpenFind(clauses: List<CommandClause>): List<CommandClause> {
        if (clauses.size < 2) return clauses
        return clauses
    }

    private fun settingTarget(text: String): String? {
        val key = compact(text.removeSuffix("settings").trim())
        if (key in SETTING_KEYS) return key
        SETTING_KEYS.firstOrNull { key.startsWith(it) || it.startsWith(key) && key.length >= 4 }?.let { return it }
        return null
    }

    private fun canonicalSetting(setting: String): String = when (compact(setting)) {
        "wifi", "wlan" -> "Wi-Fi"
        "bluetooth" -> "Bluetooth"
        "display" -> "Display"
        "battery" -> "Battery"
        "location" -> "Location"
        "nfc" -> "NFC"
        "hotspot" -> "Hotspot"
        "airplane", "airplanemode" -> "Airplane mode"
        "notifications" -> "Notifications"
        "sound", "volume" -> "Sound"
        "apps" -> "Apps"
        "storage" -> "Storage"
        "aboutphone", "about" -> "About phone"
        else -> setting.replaceFirstChar { it.titlecase() }
    }

    private fun looksLikeMath(text: String): Boolean {
        val expression = normalizeMath(text)
        return expression.any { it.isDigit() } && expression.any { it in "+-*/=" }
    }

    private fun normalizeMath(raw: String): String {
        var text = raw.lowercase()
        MATH_WORDS.forEach { (pattern, replacement) ->
            text = pattern.replace(text, replacement)
        }
        text = text.replace(Regex("(?<=\\d)\\s*[x×]\\s*(?=\\d)"), "*")
        return buildString {
            text.forEach { ch ->
                when (ch) {
                    in '0'..'9', '.', '+', '-', '*', '/', '=' -> append(ch)
                    '−' -> append('-')
                    '×' -> append('*')
                    '÷' -> append('/')
                }
            }
        }
    }

    private fun compact(value: String): String =
        value.lowercase().replace(Regex("[^a-z0-9]+"), "")

    private val HOME = Regex("^(please\\s+)?((go|return)\\s+)?home$", RegexOption.IGNORE_CASE)
    private val BACK = Regex("^(please\\s+)?((go|press)\\s+)?back$", RegexOption.IGNORE_CASE)
    private val INFO = Regex("\\b(device info|phone info|what phone)\\b", RegexOption.IGNORE_CASE)
    private val SCREEN = Regex(
        "\\b(what('?s| is) on (the )?screen|read (the )?screen|show (the )?ui|ui tree)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val OPEN = Regex("^(?:please\\s+)?(?:open|launch|start)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val OPEN_PREFIX = Regex("^(?:please\\s+)?(?:open|launch|start)\\s+", RegexOption.IGNORE_CASE)
    private val CLOSE = Regex("^(?:please\\s+)?(?:close|exit)(?:\\s+(?:the\\s+)?(.+))?$", RegexOption.IGNORE_CASE)
    private val SCROLL = Regex("\\bscroll\\s+(up|down|left|right)\\b", RegexOption.IGNORE_CASE)
    private val FIND = Regex("^(?:please\\s+)?(?:find|look for|locate|go to)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val CALCULATE = Regex(
        "^(?:please\\s+)?(?:calculate|compute|evaluate|what(?:'s| is))\\s+(.+)$",
        RegexOption.IGNORE_CASE,
    )
    private val OPEN_SEARCH = Regex(
        "^(?:please\\s+)?(?:open|launch|start)\\s+(.+?)\\s+search(?:\\s+for)?\\s+(.+)$",
        RegexOption.IGNORE_CASE,
    )
    private val SEARCH_IN_APP = Regex(
        "^search(?:\\s+for)?\\s+(.+?)\\s+(?:on|in)\\s+(.+)$",
        RegexOption.IGNORE_CASE,
    )
    private val SEARCH_ONLY = Regex("^search(?:\\s+for)?\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val SETTING_PAGE = Regex("^(?:the\\s+)?(.+?)\\s+settings$", RegexOption.IGNORE_CASE)
    private val SPLIT_HARD = Regex("\\s*(?:,|;|\\band then\\b|\\bthen\\b|\\bafter that\\b)\\s*", RegexOption.IGNORE_CASE)
    private val SPLIT_AND = Regex(
        "\\s+and\\s+(?=(?:open|launch|start|close|exit|search|find|look(?:\\s+for)?|calculate|compute|scroll|go|press)\\b)",
        RegexOption.IGNORE_CASE,
    )
    private val CLAUSE_STOP = Regex(
        "\\s+(?:and|then|to|for|in|on|search|find|calculate)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val PHRASE_FIXES = listOf(
        Regex("\\bcali[-\\s]?clat[eo]r\\b", RegexOption.IGNORE_CASE) to "calculator",
        Regex("\\bcaliclilator\\b", RegexOption.IGNORE_CASE) to "calculator",
        Regex("\\bcalculater\\b", RegexOption.IGNORE_CASE) to "calculator",
        Regex("\\byou\\s+tube\\b", RegexOption.IGNORE_CASE) to "youtube",
        Regex("\\bwi[\\s-]?fi\\b", RegexOption.IGNORE_CASE) to "wifi",
        Regex("\\bplay\\s*store\\b", RegexOption.IGNORE_CASE) to "play store",
        Regex("\\bblue\\s+tooth\\b", RegexOption.IGNORE_CASE) to "bluetooth",
    )

    private val MATH_WORDS = listOf(
        Regex("\\bmultiplied by\\b") to "*",
        Regex("\\bmultiply by\\b") to "*",
        Regex("\\btimes\\b") to "*",
        Regex("\\bcross\\b") to "*",
        Regex("\\binto\\b") to "*",
        Regex("\\bdivided by\\b") to "/",
        Regex("\\bdivide by\\b") to "/",
        Regex("\\bplus\\b") to "+",
        Regex("\\bminus\\b") to "-",
        Regex("\\bequals\\b") to "=",
    )

    private val DEFAULT_APPS = listOf(
        "YouTube", "Chrome", "Settings", "Calculator", "Maps", "Gmail", "Photos",
        "Play Store", "Messages", "Phone", "Camera", "Clock", "Calendar", "Files",
        "WhatsApp",
    )

    private val APP_CANONICAL = mapOf(
        "youtube" to "YouTube",
        "chrome" to "Chrome",
        "settings" to "Settings",
        "setting" to "Settings",
        "calculator" to "Calculator",
        "calc" to "Calculator",
        "maps" to "Maps",
        "gmail" to "Gmail",
        "photos" to "Photos",
        "playstore" to "Play Store",
        "messages" to "Messages",
        "phone" to "Phone",
        "camera" to "Camera",
        "clock" to "Clock",
        "calendar" to "Calendar",
        "files" to "Files",
        "whatsapp" to "WhatsApp",
    )

    private val SETTING_KEYS = setOf(
        "wifi", "wlan", "bluetooth", "display", "battery", "location", "nfc",
        "hotspot", "airplane", "airplanemode", "notifications", "sound", "volume",
        "apps", "storage", "aboutphone", "about",
    )

    private val SETTING_QUERIES = mapOf(
        "wifi" to listOf("Wi-Fi", "WiFi", "WLAN"),
        "wlan" to listOf("Wi-Fi", "WiFi", "WLAN"),
        "bluetooth" to listOf("Bluetooth"),
        "display" to listOf("Display"),
        "battery" to listOf("Battery"),
        "location" to listOf("Location"),
        "nfc" to listOf("NFC"),
        "hotspot" to listOf("Hotspot", "Hotspot & tethering"),
        "airplane" to listOf("Airplane mode", "Aeroplane mode"),
        "airplanemode" to listOf("Airplane mode"),
        "notifications" to listOf("Notifications"),
        "sound" to listOf("Sound", "Sound & vibration"),
        "volume" to listOf("Sound", "Volume"),
        "apps" to listOf("Apps"),
        "storage" to listOf("Storage"),
        "aboutphone" to listOf("About phone"),
        "about" to listOf("About phone"),
    )

    private val SETTING_PARENTS = mapOf(
        "wifi" to listOf("Network and internet", "Network & internet", "Connections", "Network & Internet"),
        "wlan" to listOf("Network and internet", "Connections"),
        "hotspot" to listOf("Network and internet", "Connections"),
        "airplane" to listOf("Network and internet", "Connections"),
    )
}

data class ParsedInstruction(
    val original: String,
    val normalized: String,
    val clauses: List<CommandClause>,
) {
    val isFullyUnderstood: Boolean
        get() = clauses.isNotEmpty() && clauses.none { it is CommandClause.Unknown }

    val openedApps: List<String>
        get() = clauses.mapNotNull { (it as? CommandClause.OpenApp)?.appName }
}

sealed class CommandClause {
    data class OpenApp(val appName: String) : CommandClause()
    data class Search(val appName: String?, val query: String) : CommandClause()
    data class FindOnScreen(val query: String) : CommandClause()
    data class Calculate(val expression: String) : CommandClause()
    data class CloseApp(val appName: String?) : CommandClause()
    data class Scroll(val direction: String) : CommandClause()
    data object Home : CommandClause()
    data object Back : CommandClause()
    data object ReadScreen : CommandClause()
    data object DeviceInfo : CommandClause()
    data class Unknown(val text: String) : CommandClause()
}
