package com.nathan.tidy

import android.content.pm.ApplicationInfo

/**
 * Hints only — NOT buckets. Each app gets a weighted bag of features (what it is, who made it,
 * words in its name). The Organizer then clusters YOUR apps by how similar those bags are plus how
 * you actually use them, so the groups that come out depend entirely on what's installed.
 */
object Knowledge {

    private val exact: Map<String, String> = HashMap<String, String>().apply {
        fun put(c: String, vararg p: String) = p.forEach { this[it] = c }

        put("social",
            "com.instagram.android", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
            "com.snapchat.android", "com.facebook.katana", "com.facebook.lite", "com.twitter.android",
            "com.instagram.barcelona", "com.reddit.frontpage", "com.pinterest", "com.tumblr",
            "com.linkedin.android", "com.bereal.ft", "org.joinmastodon.android", "xyz.blueskyweb.app",
            "com.lemon8.android", "com.yubo.app", "com.locket.Locket", "com.discord.social")
        put("chat",
            "com.whatsapp", "com.whatsapp.w4b", "com.facebook.orca", "org.telegram.messenger",
            "org.thoughtcrime.securesms", "com.discord", "com.samsung.android.messaging",
            "com.google.android.apps.messaging", "com.google.android.apps.dynamite",
            "com.Slack", "com.kakao.talk", "jp.naver.line.android", "com.viber.voip",
            "com.tencent.mm", "com.skype.raider", "com.groupme.android", "kik.android",
            "com.google.android.apps.tachyon", "com.textra", "com.textnow", "com.pinger.textfree")
        put("video",
            "com.google.android.youtube", "com.google.android.apps.youtube.kids", "com.netflix.mediaclient",
            "com.disney.disneyplus", "com.hulu.plus", "com.amazon.avod.thirdpartyclient",
            "com.wbd.stream", "com.hbo.hbonow", "tv.twitch.android.app", "com.crunchyroll.crunchyroid",
            "com.peacocktv.peacockandroid", "com.cbs.app", "com.plexapp.android", "org.videolan.vlc",
            "com.google.android.videos", "com.tubitv", "com.pluto.tv", "com.vudu.android.app",
            "com.samsung.android.tvplus", "com.kick.mobile", "com.mxtech.videoplayer.ad",
            "com.google.android.apps.youtube.unplugged", "com.fubo.firetv.screen", "com.sling")
        put("music",
            "com.spotify.music", "com.google.android.apps.youtube.music", "com.apple.android.music",
            "com.soundcloud.android", "com.pandora.android", "com.audible.application",
            "com.shazam.android", "com.aspiro.tidal", "deezer.android.app", "com.amazon.mp3",
            "com.google.android.apps.podcasts", "au.com.shiftyjelly.pocketcasts", "com.iheartradio.connect",
            "com.sec.android.app.voicenote", "com.sec.android.app.music", "com.samsung.android.app.soundpicker")
        put("photos",
            "com.sec.android.app.camera", "com.sec.android.gallery3d", "com.google.android.apps.photos",
            "com.google.android.GoogleCamera", "com.snapseed", "com.niksoftware.snapseed",
            "com.adobe.lrmobile", "com.vsco.cam", "com.picsart.studio", "com.lemon.lvoverseas",
            "com.camerasideas.instashot", "com.canva.editor", "com.samsung.android.app.camera.sticker.facearavatar.preload",
            "com.samsung.android.arzone", "com.samsung.android.app.vstudio", "com.adobe.psmobile",
            "com.google.android.apps.photos.scanner", "com.lightricks.facetune.free")
        put("games",
            "com.roblox.client", "com.mojang.minecraftpe", "com.supercell.clashroyale",
            "com.supercell.clashofclans", "com.supercell.brawlstars", "com.king.candycrushsaga",
            "com.innersloth.spacemafia", "com.kiloo.subwaysurf", "com.miHoYo.GenshinImpact",
            "com.activision.callofduty.shooter", "com.tencent.ig", "com.dts.freefireth",
            "com.epicgames.fortnite", "com.chess", "com.samsung.android.game.gamehome",
            "com.google.android.play.games", "com.nathan.immortalpath", "com.nathan.immortal", "com.valvesoftware.android.steam.community",
            "com.microsoft.xboxone.smartglass", "com.microsoft.xcloud", "com.scee.psxandroid",
            "com.playstation.remoteplay", "com.nianticlabs.pokemongo", "com.pokemon.pokemontcg",
            "com.HoYoverse.hkrpgoversea", "com.ea.gp.fifamobile", "com.nintendo.zara")
        put("ai",
            "com.openai.chatgpt", "com.anthropic.claude", "com.google.android.apps.bard",
            "ai.perplexity.app.android", "com.microsoft.copilot", "ai.character.app",
            "com.deepseek.chat", "ai.x.grok", "com.quora.poe", "com.google.android.apps.labs.language.tailwind")
        put("work",
            "com.google.android.gm", "com.google.android.calendar", "com.google.android.apps.docs",
            "com.google.android.apps.docs.editors.docs", "com.google.android.apps.docs.editors.sheets",
            "com.google.android.apps.docs.editors.slides", "com.google.android.keep",
            "com.google.android.apps.classroom", "com.microsoft.office.outlook", "com.microsoft.office.word",
            "com.microsoft.office.excel", "com.microsoft.office.powerpoint", "com.microsoft.office.officehubrow",
            "com.microsoft.office.onenote", "com.microsoft.teams", "com.microsoft.skydrive",
            "com.microsoft.todos", "notion.id", "com.dropbox.android", "us.zoom.videomeetings",
            "com.samsung.android.app.notes", "com.samsung.android.calendar", "com.samsung.android.email.provider",
            "com.instructure.candroid", "com.schoology.app", "com.quizlet.quizletandroid",
            "com.duolingo", "org.khanacademy.android", "com.microblink.photomath", "com.desmos.calculator",
            "com.plecoapps.pleco", "com.ichi2.anki", "co.brainly", "com.github.android",
            "com.trello", "com.asana.app", "com.evernote", "com.todoist", "com.adobe.reader",
            "com.google.android.apps.tasks", "com.google.android.apps.meetings", "com.chegg",
            "com.remind101", "com.google.android.apps.education.bloom", "com.gauthmath")
        put("money",
            "com.amazon.mShop.android.shopping", "com.ebay.mobile", "com.etsy.android",
            "com.walmart.android", "com.target.ui", "com.einnovation.temu", "com.zzkko",
            "com.contextlogic.wish", "com.offerup", "com.mercariapp.mercari", "com.depop",
            "com.stockx.stockx", "com.nike.omega", "com.paypal.android.p2pmobile", "com.venmo",
            "com.squareup.cash", "com.zellepay.zelle", "com.chase.sig.android", "com.wf.wellsfargomobile",
            "com.infonow.bofa", "com.capitalone.mobile.banking", "com.robinhood.android",
            "com.coinbase.android", "com.samsung.android.spay", "com.google.android.apps.walletnfcrel",
            "com.creditkarma.mobile", "com.greenlight.android", "com.step.android", "com.ally.MobileBanking",
            "com.discoverfinancial.mobile", "com.sofi.mobile", "com.aliexpress.buyer", "com.costco.app.android",
            "com.bestbuy.android", "com.homedepot", "com.fetchrewards.fetchrewards.hhgg", "com.ibotta.android")
        put("food",
            "com.dd.doordash", "com.ubercab.eats", "com.grubhub.android", "com.instacart.client",
            "com.starbucks.mobilecard", "com.mcdonalds.app", "com.chipotle.ordering", "com.tacobell.ordering",
            "com.dominospizza", "com.chickfila.cfaflagship", "com.wendys.nutritionapp", "com.yum.pizzahut",
            "com.subway.mobile.subwayapp03", "com.postmates.android", "com.panera.bread",
            "com.dutchbros.loyalty", "com.sonic.sonicdrivein", "com.raisingcanes.app")
        put("travel",
            "com.google.android.apps.maps", "com.waze", "com.ubercab", "me.lyft.android",
            "com.airbnb.android", "com.booking", "com.expedia.bookings", "com.tripadvisor.tripadvisor",
            "com.southwestairlines.mobile", "com.united.mobile.android", "com.delta.mobile.android",
            "com.aa.android", "com.gasbuddy.mobile", "com.transit", "com.google.android.apps.mapslite",
            "com.onxmaps.onxhunt", "com.onxmaps.backcountry", "com.alltrails.alltrails",
            "com.epicpass.android", "com.ikonpass.app", "com.hopper.mountainview.play")
        put("health",
            "com.sec.android.app.shealth", "com.google.android.apps.fitness", "com.strava",
            "com.myfitnesspal.android", "com.calm.android", "com.getsomeheadspace.android",
            "org.iggymedia.periodtracker", "com.fitbit.FitbitMobile", "com.nike.plusgps",
            "com.planetfitness.android", "com.cvs.launchers.cvs", "com.walgreens.android",
            "com.samsung.android.app.watchmanager", "com.garmin.android.apps.connectmobile",
            "com.ouraring.oura", "com.whoop.android", "com.hevy", "com.fitbod.fitbod")
        put("news",
            "com.google.android.apps.magazines", "flipboard.app", "com.amazon.kindle",
            "wp.wattpad", "com.naver.linewebtoon", "com.medium.reader", "org.wikipedia",
            "com.nytimes.android", "com.cnn.mobile.android.phone", "com.foxnews.android",
            "bbc.mobile.news.ww", "com.apnews", "com.google.android.apps.books", "com.samsung.android.app.spage",
            "com.reddit.news", "com.substack.app")
        put("tools",
            "com.android.chrome", "org.mozilla.firefox", "com.brave.browser", "com.opera.browser",
            "com.sec.android.app.sbrowser", "com.microsoft.emmx", "com.duckduckgo.mobile.android",
            "com.google.android.googlequicksearchbox", "com.google.android.apps.translate",
            "com.google.android.apps.authenticator2", "com.azure.authenticator", "com.x8bit.bitwarden",
            "com.tailscale.ipn", "com.termux", "com.sec.android.app.popupcalculator",
            "com.google.android.calculator", "com.sec.android.app.clockpackage", "com.google.android.deskclock",
            "com.sec.android.app.myfiles", "com.google.android.apps.nbu.files", "com.sec.android.daemonapp",
            "com.google.android.apps.weather", "com.weather.Weather", "com.accuweather.android",
            "com.samsung.android.app.smartcapture", "com.google.ar.lens", "com.teamviewer.teamviewer.market.mobile",
            "com.anydesk.anydeskandroid", "com.microsoft.rdc.androidx", "com.nordvpn.android",
            "com.cloudflare.onedotonedotonedot", "com.google.android.apps.recorder",
            "com.samsung.android.oneconnect", "com.google.android.apps.chromecast.app",
            "com.samsung.android.app.reminder", "com.sec.android.app.kidshome", "com.google.android.apps.googleassistant",
            "com.samsung.android.voc", "com.qrcodescanner.barcodescanner", "com.nathan.smaclauncher",
            "com.nathan.pcremote", "com.nathan.powdercast", "com.nathan.reelgrabber")
        put("system",
            "com.android.settings", "com.android.vending", "com.sec.android.app.samsungapps",
            "com.samsung.android.dialer", "com.google.android.dialer", "com.samsung.android.app.contacts",
            "com.google.android.contacts", "com.samsung.android.lool", "com.samsung.android.sm.devicesecurity",
            "com.samsung.android.app.tips", "com.samsung.android.bixby.agent", "com.samsung.android.forest",
            "com.samsung.android.smartswitchassistant", "com.sec.android.easyMover", "com.samsung.knox.securefolder",
            "com.samsung.android.fmm", "com.samsung.android.app.find", "com.google.android.apps.wellbeing",
            "com.samsung.android.themestore", "com.samsung.android.goodlock", "com.google.android.gms",
            "com.android.stk", "com.samsung.android.app.galaxyfinder", "com.google.android.apps.safetyhub",
            "com.samsung.android.mobileservice", "com.samsung.android.scloud", "com.osp.app.signin",
            "com.google.android.apps.subscriptions.red", "com.google.android.feedback",
            "com.samsung.android.app.updatecenter", "com.wssyncmldm", "com.sec.android.soagent")
    }

    // Order matters: earlier rules win (e.g. "chatgpt" must hit AI before "chat" hits Messages).
    // A keyword starting with '=' must match a whole word; anything else matches as a substring.
    private val rules: List<Pair<String, List<String>>> = listOf(
        "ai" to listOf("chatgpt", "openai", "anthropic", "claude", "gemini", "perplexity", "copilot",
            "character.ai", "deepseek", "grok", "=ai", "=gpt"),
        "games" to listOf("game", "puzzle", "solitaire", "chess", "sudoku", "roblox", "minecraft",
            "supercell", "rockstar", "mihoyo", "hoyoverse", "epicgames", "gameloft", "zynga", "rovio",
            "playrix", "miniclip", "voodoo", "ketchapp", "kiloo", "unity3d", "=arcade", "=rpg", "=idle",
            "simulator", "tycoon", "racing", "shooter"),
        "food" to listOf("food", "ubereats", "doordash", "grubhub", "pizza", "starbucks", "mcdonald",
            "chipotle", "tacobell", "burger", "dominos", "chickfila", "wendys", "instacart", "restaurant",
            "recipe", "=eats", "coffee", "donut"),
        "chat" to listOf("messenger", "messag", "=chat", "whatsapp", "telegram", "signal", "discord",
            "=sms", "=mms", "=im", "texting", "=text"),
        "social" to listOf("social", "instagram", "tiktok", "snapchat", "facebook", "twitter",
            "threads", "reddit", "bereal", "pinterest", "tumblr", "linkedin", "mastodon", "bluesky", "dating",
            "tinder", "bumble", "hinge"),
        "music" to listOf("music", "spotify", "soundcloud", "pandora", "audible", "podcast", "radio",
            "shazam", "tidal", "deezer", "audio", "=fm", "karaoke", "tuner", "=mp3", "songs", "piano", "guitar"),
        "video" to listOf("video", "=tv", "movie", "stream", "netflix", "hulu", "disney", "youtube",
            "twitch", "crunchyroll", "hbo", "=max", "peacock", "paramount", "anime", "cinema", "player"),
        "photos" to listOf("camera", "photo", "gallery", "=pics", "snapseed", "lightroom", "vsco",
            "picsart", "capcut", "inshot", "selfie", "collage", "=cam", "wallpaper"),
        "health" to listOf("health", "=fit", "fitness", "workout", "=gym", "strava", "sleep",
            "meditat", "period", "medical", "pharmacy", "diet", "calorie", "nutrition", "yoga", "=run",
            "running", "therapy", "doctor", "hospital", "insurance"),
        "money" to listOf("bank", "=pay", "paypal", "payment", "wallet", "venmo", "cashapp", "=cash",
            "finance", "credit", "invest", "=stock", "stocks", "crypto", "coinbase", "robinhood", "shop",
            "amazon", "ebay", "etsy", "walmart", "target", "temu", "shein", "offerup", "mercari", "depop",
            "coupon", "=deals", "rewards", "budget", "money", "mortgage", "loan"),
        "travel" to listOf("maps", "=map", "waze", "uber", "lyft", "transit", "travel", "airbnb",
            "booking", "expedia", "airline", "airlines", "flight", "hotel", "=trip", "tripadvisor",
            "gasbuddy", "parking", "=ski", "trails", "rental", "=bus", "=train", "navigation", "=gps"),
        "news" to listOf("news", "reader", "=book", "books", "kindle", "ebook", "wattpad", "webtoon",
            "manga", "comic", "magazine", "flipboard", "wikipedia", "=bible", "quran", "=read"),
        "work" to listOf("docs", "sheets", "slides", "office", "=word", "excel", "powerpoint",
            "outlook", "=mail", "email", "calendar", "notion", "=drive", "dropbox", "onedrive", "teams",
            "=zoom", "slack", "classroom", "canvas", "schoology", "quizlet", "duolingo", "khan", "math",
            "notes", "=todo", "tasks", "evernote", "scanner", "=pdf", "school", "learn", "study",
            "=edu", "education", "student", "homework", "tutor", "language", "github", "trello", "asana",
            "planner", "=meet", "resume", "jobs", "indeed", "=work", "workspace"),
        "tools" to listOf("calculator", "=clock", "alarm", "timer", "weather", "forecast", "snow",
            "flashlight", "torch", "=file", "files", "=vpn", "browser", "chrome", "firefox", "translate",
            "keyboard", "launcher", "remote", "tailscale", "authenticator", "password", "bitwarden",
            "cleaner", "battery", "=qr", "barcode", "compass", "recorder", "termux", "downloader",
            "=tools", "utility", "utilities", "scan", "measure", "level", "=widget", "=widgets", "smart",
            "assistant", "=home", "=lens", "converter", "grabber", "=units")
    )

    private val tagNames = mapOf(
        "social" to "Social", "chat" to "Messages", "video" to "Watch", "music" to "Music",
        "photos" to "Camera & Photos", "games" to "Games", "ai" to "AI", "work" to "Work & School",
        "money" to "Shopping", "food" to "Food", "travel" to "Travel", "health" to "Health",
        "news" to "Reading", "tools" to "Tools", "system" to "System",
    )
    private val devNames = mapOf("sec" to "Samsung", "samsung" to "Samsung", "google" to "Google",
        "microsoft" to "Microsoft", "facebook" to "Meta", "instagram" to "Meta", "amazon" to "Amazon",
        "nathan" to "Made by you", "supercell" to "Supercell", "adobe" to "Adobe")
    private val family = mapOf("video" to "media", "music" to "media", "photos" to "visual",
        "social" to "people", "chat" to "people", "money" to "spend", "food" to "spend",
        "tools" to "device", "system" to "device", "work" to "learn", "news" to "learn",
        "travel" to "out", "health" to "out")
    private val tlds = setOf("com", "org", "net", "io", "co", "me", "tv", "ai", "app", "us", "jp", "au",
        "de", "uk", "in", "xyz", "air", "br", "fr")
    private val genericDev = setOf("android", "app", "apps", "mobile", "client", "inc", "studio", "games")
    private val stop = setOf("the", "for", "and", "app", "pro", "lite", "free", "mobile", "android",
        "plus", "new", "official", "beta", "your", "with", "galaxy", "samsung", "google")

    /** Feature bag, L2-normalised. Keys: t:<tag>, d:<developer>, w:<word>. */
    fun features(pkg: String, label: String, info: ApplicationInfo): Map<String, Double> {
        val f = HashMap<String, Double>()
        fun add(k: String, w: Double) { f[k] = maxOf(f[k] ?: 0.0, w) }

        exact[pkg]?.let { add("t:$it", 1.0) }

        val text = "$pkg $label".lowercase()
        val words = text.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }.toHashSet()
        for ((tag, keys) in rules) {
            if (keys.any { k -> if (k.startsWith("=")) k.substring(1) in words else text.contains(k) })
                add("t:$tag", 0.6)
        }

        @Suppress("DEPRECATION")
        if (info.flags and ApplicationInfo.FLAG_IS_GAME != 0) add("t:games", 1.0)
        when (info.category) {
            ApplicationInfo.CATEGORY_GAME -> add("t:games", 0.9)
            ApplicationInfo.CATEGORY_AUDIO -> add("t:music", 0.8)
            ApplicationInfo.CATEGORY_VIDEO -> add("t:video", 0.8)
            ApplicationInfo.CATEGORY_IMAGE -> add("t:photos", 0.8)
            ApplicationInfo.CATEGORY_SOCIAL -> add("t:social", 0.8)
            ApplicationInfo.CATEGORY_NEWS -> add("t:news", 0.8)
            ApplicationInfo.CATEGORY_MAPS -> add("t:travel", 0.8)
            ApplicationInfo.CATEGORY_PRODUCTIVITY -> add("t:work", 0.7)
            8 -> add("t:system", 0.7)
        }

        val parts = pkg.lowercase().split('.')
        val dev = if (parts.size >= 2 && parts[0] in tlds) parts[1] else parts[0]
        val devKey = if (dev == "sec") "samsung" else dev
        if (devKey !in genericDev) add("d:$devKey", 0.35)

        val isSystem = info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        if (f.keys.none { it.startsWith("t:") } && isSystem) add("t:system", 0.5)

        // broader "family" hints so lone apps find a sensible neighbour (never used as a name)
        for ((k, v) in f.toList()) if (k.startsWith("t:")) family[k.substring(2)]?.let { add("p:$it", 0.45 * v) }

        label.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 && it !in stop }
            .forEach { add("w:$it", 0.25) }

        val norm = Math.sqrt(f.values.sumOf { it * it })
        return if (norm == 0.0) f else f.mapValues { it.value / norm }
    }

    fun displayName(feature: String): String {
        val (kind, v) = feature.split(':', limit = 2).let { it[0] to it[1] }
        return when (kind) {
            "t" -> tagNames[v] ?: v.replaceFirstChar { it.uppercase() }
            "d" -> devNames[v] ?: v.replaceFirstChar { it.uppercase() }
            else -> v.replaceFirstChar { it.uppercase() }
        }
    }

    fun kindWeight(feature: String) = when (feature[0]) { 't' -> 1.0; 'd' -> 0.75; else -> 0.6 }
}
