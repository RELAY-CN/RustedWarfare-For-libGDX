package kim.der.relaycn.rwgdx.originalrml

import kim.der.relaycn.rwframework.ui.*
import java.io.File
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource

/** 无图形环境的脚本边界检查，可直接作为 JVM main 运行。 */
fun main(args: Array<String>) {
    val root = File(args.single())
    val documents = listOf("mainMenu", "singleplayer", "levelSelect", "levelOptions", "mods", "settings", "settingsKeyBinding").associateWith {
        File(root, "assets/gui/$it.rml").readText()
    }
    val commands = mutableListOf<GameCommand>()
    val requests = mutableListOf<GameContentRequest>()
    var contentSnapshot = GameContentSnapshot(
        capabilities = setOf(GameContentCapability.LOAD_SAVE, GameContentCapability.PLAY_REPLAY),
        saves = listOf(GameContentSnapshot.SavedGame("save's.rwsave", "Save & Load")),
        replays = listOf(GameContentSnapshot.Replay("record.replay", "Replay"), GameContentSnapshot.Replay("old.replay", "Old", unavailableReason = "Version mismatch")),
    )
    val elements = mutableMapOf<String, MutableMap<String, String>>()
    val content = mutableMapOf<String, String>()
    documents.values.forEach { text -> Regex("\\bid=\"([^\"]+)\"").findAll(text).forEach { elements[it.groupValues[1]] = mutableMapOf(); content[it.groupValues[1]] = "" } }
    content["body"] = documents.getValue("settings")
    val originalTemplate = documents.getValue("levelSelect").substringAfter("<div id=\"mapTemplateHolder\">")
        .substringBefore("<!-- startNew").substringBeforeLast("</div>")
    content["mapTemplateHolder"] = originalTemplate
    val opened = mutableListOf<Pair<String, String?>>()
    val client = object : GameClient, GameContent {
        override fun content() = contentSnapshot
        override fun request(request: GameContentRequest, completion: (GameContentResult) -> Unit) { requests += request; completion(GameContentResult.Success) }
        override fun snapshot() = GameSnapshot(maps = listOf(GameMap("maps/skirmish/test.tmx", "A & B <map> _ONCLICK_")), settings = listOf(GameSetting("showFps", "Sound", "false", SettingKind.BOOLEAN), GameSetting("masterVolume", "Volume", "0.5", SettingKind.NUMBER)))
        override fun subscribe(listener: GameListener) = Subscription { }
        override fun submit(command: GameCommand, completion: (CommandResult) -> Unit) { commands += command; completion(CommandResult.Success) }
    }
    val dom = object : OriginalUiScriptHost {
        override fun openDocument(path: String) { check(File(root, "assets/gui/$path").isFile) }
        override fun getAttribute(elementId: String, name: String) = elements[elementId]?.get(name)
        override fun setAttribute(elementId: String, name: String, value: String) { val attributes = elements.getValue(elementId); if (name == "checked" && value == "false") attributes.remove(name) else attributes[name] = value }
        override fun getInnerRml(elementId: String) = content[elementId]
        override fun setInnerRml(elementId: String, rml: String) { check(elementId in content); content[elementId] = rml }
    }
    val scripts = OriginalGameScripts(client, dom, { name, args ->
        when (name) {
            "isDesktop" -> true
            "isIOS", "isMobile", "isLinux", "isMac", "isVersionBeta" -> false
            "getVersionName" -> "1.15"
            "fullVersionOnlyStyle" -> ""
            "open", "openAfterHelpPopup", "openIfNotDemo" -> {
                opened += (args.first() as String) to (args.getOrNull(1) as? String)
                dom.openDocument(args.first() as String)
            }
            "backOrClose", "onShowNewScreen", "setPageMinWidthAndHeight" -> null
            else -> error("Unknown script: $name")
        }
    }, { error(it) })
    var expressionCount = 0
    documents.forEach { (name, text) ->
        val rendered = originalDocument(text, client) { expression ->
            if (expression.startsWith("i:")) "测试" else {
                expressionCount++
                scripts.evaluate(expression)?.toString().orEmpty()
            }
        }
        check("header-color:" !in rendered && "border-style:" !in rendered)
        when (name) {
            "mainMenu" -> check("font-size: 37px;" in rendered && ".menuCenterOuter" in rendered)
            "levelSelect" -> {
                check("data-map-src=\"_IMG_\"" in rendered)
                check(" src=\"_IMG_\"" in mapTemplate(rendered))
            }
            "levelOptions" -> check(" src=\"thumbnail:assets:" in rendered)
            "mods" -> check("hasWorkshopSupport" !in rendered)
        }
    }
    val widgets = originalStyle(File(root, "assets/gui/rkt.rcss").readText())
    listOf("common", "forms").forEach {
        val converted = originalStyle(File(root, "assets/gui/$it.rcss").readText())
        check("background-decorator" !in converted && "font-charset:" !in converted)
        if (it == "common") {
            check(Regex("""\bbody\s*\{[^}]*font-family: Delicious;""").containsMatchIn(converted)) { "正文丢失 Delicious" }
            check(Regex("""\.needsUnicodeFont\s*\{[^}]*font-family: fallback;""").containsMatchIn(converted)) { "中文丢失 fallback" }
        }
    }
    check("icon-image" !in widgets && "input.checkbox:checked" in widgets && "407px 90px 30px 30px" in widgets)
    check("decorator: image(" in widgets)
    check(originalResourcePath("gui/lazy:thumbnail:assets:maps/normal/a_map.png") == "maps/normal/a_map.png")
    check(originalResourcePath("gui/nocolor:widgets.png") == "gui/widgets.png")
    check(expressionCount > 10)
    scripts.execute("openAfterHelpPopup('singleplayer.rml')")
    scripts.execute("open('levelSelect.rml', 'maps/skirmish'); showMaps()")
    val mapMarkup = content.getValue("mapHolder")
    check("A &amp; B" in mapMarkup)
    val mapTree = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(InputSource(StringReader("<root>$mapMarkup</root>")))
    check(mapTree.getElementsByTagName("button").length == 2)
    val buttons = mapTree.getElementsByTagName("button")
    check((buttons.item(1) as org.w3c.dom.Element).getAttribute("class") == "editButton")
    check((buttons.item(1) as org.w3c.dom.Element).getAttribute("onclick") == "")
    val image = mapTree.getElementsByTagName("img").item(0) as org.w3c.dom.Element
    check(image.getAttribute("class") == "mapImage")
    check(image.getAttribute("src") == "thumbnail:assets:maps/skirmish/test_map.png")
    check(mapTree.documentElement.textContent.contains("A & B <map> _ONCLICK_"))
    check(dom.getAttribute("mapHolder", "class") == "notSavesOnly")
    check(content.getValue("mapTemplateHolder") == originalTemplate)
    val mapAction = (buttons.item(0) as org.w3c.dom.Element).getAttribute("onclick")
    scripts.execute(mapAction)
    check(opened.last() == "levelOptions.rml" to "maps/skirmish/test.tmx")
    check(commands.isEmpty())
    check("open('levelSelect.rml', 'saves')" in documents.getValue("singleplayer"))
    scripts.execute("open('levelSelect.rml', 'saves'); showMaps()")
    check("Save &amp; Load" in content.getValue("mapHolder"))
    check(dom.getAttribute("mapHolder", "class") == "savesOnly")
    check("src=\"\"" in content.getValue("mapHolder"))
    check("loadGameEdit(" in content.getValue("mapHolder"))
    val saveAction = Regex("onclick=\"([^\"]+)\"").find(content.getValue("mapHolder"))!!.groupValues[1].replace("&#39;", "'")
    scripts.execute(saveAction)
    check(requests.last() == GameContentRequest.LoadSave("save's.rwsave"))
    scripts.execute("open('levelSelect.rml', 'replays'); showMaps(); loadReplay('record.replay')")
    check("loadReplayEdit(" in content.getValue("mapHolder"))
    check(requests.last() == GameContentRequest.PlayReplay("record.replay"))
    check(runCatching { scripts.execute("loadReplay('old.replay')") }.isFailure)
    check(runCatching { scripts.execute("loadGame('../missing')") }.isFailure)
    contentSnapshot = contentSnapshot.copy(capabilities = emptySet())
    check(runCatching { scripts.execute("loadReplay('record.replay')") }.isFailure)
    check(requests.size == 2)
    scripts.execute("loadSettings()")
    check(dom.getAttribute("showFps", "checked") == null)
    check(dom.getAttribute("networkPort", "disabled") == "disabled")
    check(dom.getAttribute("masterVolume", "disabled") == null)
    dom.setAttribute("masterVolume", "value", "0.75")
    scripts.execute("saveSettings()")
    check(commands.last() == GameCommand.ApplySettings(mapOf("showFps" to "false", "masterVolume" to "0.75")))
    check(runCatching { scripts.execute("unsupported()") }.isFailure)
    check(runCatching { scripts.execute("open('unterminated)") }.isFailure)
    check(runCatching { scripts.execute("startNew('../escape.tmx')") }.isFailure)
    check(originalResourcePath("drawable:title.png") == "res/drawable/title.png")
    check(File(root, originalInternalPath("translations/Strings.properties", true)).isFile)
    check(File(root, originalInternalPath("gui/mainMenu.rml", true)).isFile)
    check(originalInternalPath("res/drawable/title.png", true) == "res/drawable/title.png")
    check(originalInternalPath("font/Delicious-Roman.otf", true) == "font/Delicious-Roman.otf")
    check(File(root, originalInternalPath("font/Delicious-Roman.otf", true)).isFile)
    check(originalResourcePath("font/Delicious-BoldItalic.otf") == "font/Delicious-BoldItalic.otf")
    check(originalInternalPath("gui/mainMenu.rml", false) == "gui/mainMenu.rml")
    check(File(root, originalResourcePath("drawable:title.png")).isFile)
    check(originalResourcePath("base:assets/gui/mainMenu.rml") == "gui/mainMenu.rml")
    check(originalResourcePath("gui/../gui/common.rcss") == "gui/common.rcss")
    listOf("../secret", "drawable:../../secret", "https://example/a", "/absolute", "C:\\secret").forEach { path -> check(runCatching { originalResourcePath(path) }.isFailure) }
    println("Original documents: $expressionCount expressions, original map template and options navigation, save load, replay playback, unsupported settings, resource and traversal checks passed")
}
