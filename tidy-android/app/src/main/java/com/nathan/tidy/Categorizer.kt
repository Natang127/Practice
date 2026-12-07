package com.nathan.tidy

import android.content.pm.ApplicationInfo

/**
 * Groups, in display order. [parentName] is where a group folds into when it would
 * only hold a single app (keeps the drawer from filling up with 1-app sections).
 */
enum class Cat(val title: String, val color: Int, val parentName: String?) {
    SOCIAL("Social", 0xFFFF5C8A.toInt(), null),
    CHAT("Messages", 0xFF4ADE80.toInt(), "SOCIAL"),
    VIDEO("Watch", 0xFFFF6B4A.toInt(), null),
    MUSIC("Music & Audio", 0xFFB57BFF.toInt(), "VIDEO"),
    PHOTOS("Camera & Photos", 0xFFFFC94A.toInt(), null),
    GAMES("Games", 0xFF7CE7FF.toInt(), null),
    AI("AI", 0xFF9EF0C9.toInt(), "TOOLS"),
    WORK("Work & School", 0xFF5B9DFF.toInt(), null),
    MONEY("Shopping & Money", 0xFF3DDC97.toInt(), null),
    FOOD("Food & Delivery", 0xFFFF9F43.toInt(), "MONEY"),
    TRAVEL("Maps & Travel", 0xFF38BDF8.toInt(), null),
    HEALTH("Health & Fitness", 0xFFF472B6.toInt(), null),
    NEWS("News & Reading", 0xFFCBD5E1.toInt(), null),
    TOOLS("Tools", 0xFF94A3B8.toInt(), null),
    SYSTEM("System", 0xFF64748B.toInt(), null),
    OTHER("Other", 0xFF6B7280.toInt(), null);

    val parent: Cat? get() = parentName?.let { valueOf(it) }
}

/**
 * Decides a group for every app, most-trusted signal first:
 *  1. hand-curated package list (covers the popular stuff exactly)
 *  2. Android's own game flag / the category the developer declared
 *  3. keyword rules on the package name + label
 *  4. vendor/system fallbacks
 */
object Categorizer {

    private val exact: Map<String, Cat> = HashMap<String, Cat>().apply {
        fun put(c: Cat, vararg p: String) = p.forEach { this[it] = c }

        put(Cat.SOCIAL,
            "com.instagram.android", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
            "com.snapchat.android", "com.facebook.katana", "com.facebook.lite", "com.twitter.android",
            "com.instagram.barcelona", "com.reddit.frontpage", "com.pinterest", "com.tumblr",
            "com.linkedin.android", "com.bereal.ft", "org.joinmastodon.android", "xyz.blueskyweb.app",
            "com.lemon8.android", "com.yubo.app", "com.locket.Locket", "com.discord.social")
        put(Cat.CHAT,
            "com.whatsapp", "com.whatsapp.w4b", "com.facebook.orca", "org.telegram.messenger",
            "org.thoughtcrime.securesms", "com.discord", "com.samsung.android.messaging",
            "com.google.android.apps.messaging", "com.google.android.apps.dynamite",
            "com.Slack", "com.kakao.talk", "jp.naver.line.android", "com.viber.voip",
            "com.tencent.mm", "com.skype.raider", "com.groupme.android", "kik.android",
            "com.google.android.apps.tachyon", "com.textra", "com.textnow", "com.pinger.textfree")
        put(Cat.VIDEO,
            "com.google.android.youtube", "com.google.android.apps.youtube.kids", "com.netflix.mediaclient",
            "com.disney.disneyplus", "com.hulu.plus", "com.amazon.avod.thirdpartyclient",
            "com.wbd.stream", "com.hbo.hbonow", "tv.twitch.android.app", "com.crunchyroll.crunchyroid",
            "com.peacocktv.peacockandroid", "com.cbs.app", "com.plexapp.android", "org.videolan.vlc",
            "com.google.android.videos", "com.tubitv", "com.pluto.tv", "com.vudu.android.app",
            "com.samsung.android.tvplus", "com.kick.mobile", "com.mxtech.videoplayer.ad",
            "com.google.android.apps.youtube.unplugged", "com.fubo.firetv.screen", "com.sling")
        put(Cat.MUSIC,
            "com.spotify.music", "com.google.android.apps.youtube.music", "com.apple.android.music",
            "com.soundcloud.android", "com.pandora.android", "com.audible.application",
            "com.shazam.android", "com.aspiro.tidal", "deezer.android.app", "com.amazon.mp3",
            "com.google.android.apps.podcasts", "au.com.shiftyjelly.pocketcasts", "com.iheartradio.connect",
            "com.sec.android.app.voicenote", "com.sec.android.app.music", "com.samsung.android.app.soundpicker")
        put(Cat.PHOTOS,
            "com.sec.android.app.camera", "com.sec.android.gallery3d", "com.google.android.apps.photos",
            "com.google.android.GoogleCamera", "com.snapseed", "com.niksoftware.snapseed",
            "com.adobe.lrmobile", "com.vsco.cam", "com.picsart.studio", "com.lemon.lvoverseas",
            "com.camerasideas.instashot", "com.canva.editor", "com.samsung.android.app.camera.sticker.facearavatar.preload",
            "com.samsung.android.arzone", "com.samsung.android.app.vstudio", "com.adobe.psmobile",
            "com.google.android.apps.photos.scanner", "com.lightricks.facetune.free")
        put(Cat.GAMES,
            "com.roblox.client", "com.mojang.minecraftpe", "com.supercell.clashroyale",
            "com.supercell.clashofclans", "com.supercell.brawlstars", "com.king.candycrushsaga",
            "com.innersloth.spacemafia", "com.kiloo.subwaysurf", "com.miHoYo.GenshinImpact",
            "com.activision.callofduty.shooter", "com.tencent.ig", "com.dts.freefireth",
            "com.epicgames.fortnite", "com.chess", "com.samsung.android.game.gamehome",
            "com.google.android.play.games", "com.valvesoftware.android.steam.community",
            "com.microsoft.xboxone.smartglass", "com.microsoft.xcloud", "com.scee.psxandroid",
            "com.playstation.remoteplay", "com.nianticlabs.pokemongo", "com.pokemon.pokemontcg",
            "com.HoYoverse.hkrpgoversea", "com.ea.gp.fifamobile", "com.nintendo.zara")
        put(Cat.AI,
            "com.openai.chatgpt", "com.anthropic.claude", "com.google.android.apps.bard",
            "ai.perplexity.app.android", "com.microsoft.copilot", "ai.character.app",
            "com.deepseek.chat", "ai.x.grok", "com.quora.poe", "com.google.android.apps.labs.language.tailwind")
        put(Cat.WORK,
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
        put(Cat.MONEY,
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
        put(Cat.FOOD,
            "com.dd.doordash", "com.ubercab.eats", "com.grubhub.android", "com.instacart.client",
            "com.starbucks.mobilecard", "com.mcdonalds.app", "com.chipotle.ordering", "com.tacobell.ordering",
            "com.dominospizza", "com.chickfila.cfaflagship", "com.wendys.nutritionapp", "com.yum.pizzahut",
            "com.subway.mobile.subwayapp03", "com.postmates.android", "com.panera.bread",
            "com.dutchbros.loyalty", "com.sonic.sonicdrivein", "com.raisingcanes.app")
        put(Cat.TRAVEL,
            "com.google.android.apps.maps", "com.waze", "com.ubercab", "me.lyft.android",
            "com.airbnb.android", "com.booking", "com.expedia.bookings", "com.tripadvisor.tripadvisor",
            "com.southwestairlines.mobile", "com.united.mobile.android", "com.delta.mobile.android",
            "com.aa.android", "com.gasbuddy.mobile", "com.transit", "com.google.android.apps.mapslite",
            "com.onxmaps.onxhunt", "com.onxmaps.backcountry", "com.alltrails.alltrails",
            "com.epicpass.android", "com.ikonpass.app", "com.hopper.mountainview.play")
        put(Cat.HEALTH,
            "com.sec.android.app.shealth", "com.google.android.apps.fitness", "com.strava",
            "com.myfitnesspal.android", "com.calm.android", "com.getsomeheadspace.android",
            "org.iggymedia.periodtracker", "com.fitbit.FitbitMobile", "com.nike.plusgps",
            "com.planetfitness.android", "com.cvs.launchers.cvs", "com.walgreens.android",
            "com.samsung.android.app.watchmanager", "com.garmin.android.apps.connectmobile",
            "com.ouraring.oura", "com.whoop.android", "com.hevy", "com.fitbod.fitbod")
        put(Cat.NEWS,
            "com.google.android.apps.magazines", "flipboard.app", "com.amazon.kindle",
            "wp.wattpad", "com.naver.linewebtoon", "com.medium.reader", "org.wikipedia",
            "com.nytimes.android", "com.cnn.mobile.android.phone", "com.foxnews.android",
            "bbc.mobile.news.ww", "com.apnews", "com.google.android.apps.books", "com.samsung.android.app.spage",
            "com.reddit.news", "com.substack.app")
        put(Cat.TOOLS,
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
        put(Cat.SYSTEM,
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
    private val rules: List<Pair<Cat, List<String>>> = listOf(
        Cat.AI to listOf("chatgpt", "openai", "anthropic", "claude", "gemini", "perplexity", "copilot",
            "character.ai", "deepseek", "grok", "=ai", "=gpt"),
        Cat.GAMES to listOf("game", "puzzle", "solitaire", "chess", "sudoku", "roblox", "minecraft",
            "supercell", "rockstar", "mihoyo", "hoyoverse", "epicgames", "gameloft", "zynga", "rovio",
            "playrix", "miniclip", "voodoo", "ketchapp", "kiloo", "unity3d", "=arcade", "=rpg", "=idle",
            "simulator", "tycoon", "racing", "shooter"),
        Cat.FOOD to listOf("food", "ubereats", "doordash", "grubhub", "pizza", "starbucks", "mcdonald",
            "chipotle", "tacobell", "burger", "dominos", "chickfila", "wendys", "instacart", "restaurant",
            "recipe", "=eats", "coffee", "donut"),
        Cat.CHAT to listOf("messenger", "messag", "=chat", "whatsapp", "telegram", "signal", "discord",
            "=sms", "=mms", "=im", "texting", "=text"),
        Cat.SOCIAL to listOf("social", "instagram", "tiktok", "snapchat", "facebook", "twitter",
            "threads", "reddit", "bereal", "pinterest", "tumblr", "linkedin", "mastodon", "bluesky", "dating",
            "tinder", "bumble", "hinge"),
        Cat.MUSIC to listOf("music", "spotify", "soundcloud", "pandora", "audible", "podcast", "radio",
            "shazam", "tidal", "deezer", "audio", "=fm", "karaoke", "tuner", "=mp3", "songs", "piano", "guitar"),
        Cat.VIDEO to listOf("video", "=tv", "movie", "stream", "netflix", "hulu", "disney", "youtube",
            "twitch", "crunchyroll", "hbo", "=max", "peacock", "paramount", "anime", "cinema", "player"),
        Cat.PHOTOS to listOf("camera", "photo", "gallery", "=pics", "snapseed", "lightroom", "vsco",
            "picsart", "capcut", "inshot", "selfie", "collage", "=cam", "wallpaper"),
        Cat.HEALTH to listOf("health", "=fit", "fitness", "workout", "=gym", "strava", "sleep",
            "meditat", "period", "medical", "pharmacy", "diet", "calorie", "nutrition", "yoga", "=run",
            "running", "therapy", "doctor", "hospital", "insurance"),
        Cat.MONEY to listOf("bank", "=pay", "paypal", "payment", "wallet", "venmo", "cashapp", "=cash",
            "finance", "credit", "invest", "=stock", "stocks", "crypto", "coinbase", "robinhood", "shop",
            "amazon", "ebay", "etsy", "walmart", "target", "temu", "shein", "offerup", "mercari", "depop",
            "coupon", "=deals", "rewards", "budget", "money", "mortgage", "loan"),
        Cat.TRAVEL to listOf("maps", "=map", "waze", "uber", "lyft", "transit", "travel", "airbnb",
            "booking", "expedia", "airline", "airlines", "flight", "hotel", "=trip", "tripadvisor",
            "gasbuddy", "parking", "=ski", "trails", "rental", "=bus", "=train", "navigation", "=gps"),
        Cat.NEWS to listOf("news", "reader", "=book", "books", "kindle", "ebook", "wattpad", "webtoon",
            "manga", "comic", "magazine", "flipboard", "wikipedia", "=bible", "quran", "=read"),
        Cat.WORK to listOf("docs", "sheets", "slides", "office", "=word", "excel", "powerpoint",
            "outlook", "=mail", "email", "calendar", "notion", "=drive", "dropbox", "onedrive", "teams",
            "=zoom", "slack", "classroom", "canvas", "schoology", "quizlet", "duolingo", "khan", "math",
            "notes", "=todo", "tasks", "evernote", "scanner", "=pdf", "school", "learn", "study",
            "=edu", "education", "student", "homework", "tutor", "language", "github", "trello", "asana",
            "planner", "=meet", "resume", "jobs", "indeed", "=work", "workspace"),
        Cat.TOOLS to listOf("calculator", "=clock", "alarm", "timer", "weather", "forecast", "snow",
            "flashlight", "torch", "=file", "files", "=vpn", "browser", "chrome", "firefox", "translate",
            "keyboard", "launcher", "remote", "tailscale", "authenticator", "password", "bitwarden",
            "cleaner", "battery", "=qr", "barcode", "compass", "recorder", "termux", "downloader",
            "=tools", "utility", "utilities", "scan", "measure", "level", "=widget", "=widgets", "smart",
            "assistant", "=home", "=lens", "converter", "grabber", "=units")
    )

    fun categorize(pkg: String, label: String, info: ApplicationInfo): Cat {
        exact[pkg]?.let { return it }

        val text = "$pkg $label".lowercase()
        val words = text.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }.toHashSet()
        val kw = keywordMatch(text, words)

        @Suppress("DEPRECATION")
        if (info.flags and ApplicationInfo.FLAG_IS_GAME != 0) return Cat.GAMES

        when (info.category) {
            ApplicationInfo.CATEGORY_GAME -> return Cat.GAMES
            ApplicationInfo.CATEGORY_AUDIO -> return Cat.MUSIC
            ApplicationInfo.CATEGORY_VIDEO -> return Cat.VIDEO
            ApplicationInfo.CATEGORY_IMAGE -> return Cat.PHOTOS
            ApplicationInfo.CATEGORY_SOCIAL -> return if (kw == Cat.CHAT) Cat.CHAT else Cat.SOCIAL
            ApplicationInfo.CATEGORY_NEWS -> return Cat.NEWS
            ApplicationInfo.CATEGORY_MAPS -> return if (kw == Cat.FOOD) Cat.FOOD else Cat.TRAVEL
        }

        if (kw != null) return kw

        if (info.category == ApplicationInfo.CATEGORY_PRODUCTIVITY) return Cat.WORK
        if (info.category == 8 /* CATEGORY_ACCESSIBILITY, API 31 */) return Cat.SYSTEM

        val vendor = pkg.startsWith("com.samsung.") || pkg.startsWith("com.sec.") ||
            pkg.startsWith("com.android.") || pkg.startsWith("com.google.android.") ||
            pkg.startsWith("com.osp.") || pkg.startsWith("com.qualcomm.")
        if (vendor) return Cat.SYSTEM

        val system = info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        if (system) return Cat.SYSTEM

        return Cat.OTHER
    }

    private fun keywordMatch(text: String, words: Set<String>): Cat? {
        for ((cat, keys) in rules) {
            for (k in keys) {
                val hit = if (k.startsWith("=")) k.substring(1) in words else text.contains(k)
                if (hit) return cat
            }
        }
        return null
    }
}
