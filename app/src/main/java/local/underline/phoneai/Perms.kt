package local.underline.phoneai

/**
 * Every permission and special access a phone assistant can hold, with the settings page that grants it and one plain
 * reason. 3.8 declares them all and adds "모두 켜기": the runtime ones are asked in one go, then each special-access
 * page is opened one by one, with a count "N개 중 M개 켜짐". The person grants every one; the app never clicks a grant
 * itself or goes around a restricted setting. Official lines:
 *  - runtime: "The system assigns the `dangerous` protection level to runtime permissions." (Permissions on Android)
 *  - special: "Unlike runtime permissions, there is no permission dialog." "the user must grant special permissions from
 *    the Special App Access page in system settings." "Apps can send users there using an intent"
 *    (developer.android.com/training/permissions/requesting-special, read 2026-12-01)
 *  - computer only ([Kind.ADB]): not grantable on the phone; the owner may grant from their own computer with
 *    `adb shell pm grant local.underline.phoneai <permission>`: "Grant a permission to an app. On devices running Android 6.0
 *    (API level 23) and higher, the permission can be any permission declared in the app manifest." and for a fresh install
 *    "-g: Grant all permissions listed in the app manifest." (developer.android.com/tools/adb, pm table, read 2026-12-01).
 * Pure, JVM-tested.
 */
object Perms {
    enum class Kind { RUNTIME, SPECIAL, ACCESSIBILITY, BATTERY, RESTRICTED, ADB, NOT_BUILT }

    data class Item(
        val key: String, val name: String, val why: String, val kind: Kind,
        val settingsAction: String? = null, val permission: String? = null,
        val minSdk: Int = 31, val withPackage: Boolean = false,
        /** Runtime permissions Android only grants after another one (background location after fine location). */
        val after: String? = null,
    ) {
        /** True when the app has a feature that uses it today; the rest are declared so the person can turn them on now. */
        val used: Boolean get() = key in USED
    }

    /** Items the app uses today (3.8). Everything else is declared and grantable, and said plainly as not used yet. */
    val USED = setOf("mic", "camera", "notify", "control", "restricted", "battery", "write", "secure", "files", "photos", "videos", "audio", "photos_some", "calendar", "contacts", "call", "answer", "notify")

    private const val P = "android.permission."
    private fun rt(key: String, name: String, why: String, perm: String, minSdk: Int = 31, after: String? = null) =
        Item(key, name, why, Kind.RUNTIME, permission = P + perm, minSdk = minSdk, after = after?.let { P + it })
    private fun sp(key: String, name: String, why: String, action: String, perm: String?, minSdk: Int = 31, pkg: Boolean = true) =
        Item(key, name, why, Kind.SPECIAL, "android.settings.$action", perm?.let { P + it }, minSdk, pkg)

    val ALL = listOf(
        // runtime (asked in one go)
        rt("mic", "마이크", "말을 듣고 대답하려고", "RECORD_AUDIO"),
        rt("camera", "카메라", "물으면 장면을 보고 판단하려고", "CAMERA"),
        rt("notify", "알림 보내기", "라이브 대화 중임을 알리고 멈춤 단추를 보이려고", "POST_NOTIFICATIONS", 33),
        rt("contacts", "연락처 읽기", "\"엄마에게 전화\"처럼 이름으로 사람을 찾으려고", "READ_CONTACTS"),
        rt("contacts_w", "연락처 바꾸기", "말로 연락처를 더하거나 고치려고(매번 확인)", "WRITE_CONTACTS"),
        rt("accounts", "계정 목록", "휴대폰에 있는 계정 이름을 알려고", "GET_ACCOUNTS"),
        rt("calendar", "달력 읽기", "오늘 일정을 말해 주려고", "READ_CALENDAR"),
        rt("calendar_w", "달력 쓰기", "말로 일정을 넣으려고(매번 확인)", "WRITE_CALENDAR"),
        rt("loc_fine", "정확한 위치", "길 찾기에서 지금 있는 곳을 쓰려고", "ACCESS_FINE_LOCATION"),
        rt("loc_coarse", "대략 위치", "날씨·근처처럼 대략 위치만 필요할 때", "ACCESS_COARSE_LOCATION"),
        rt("loc_bg", "뒤에서도 위치", "라이브 대화가 뒤에 있을 때도 길 안내를 이어 가려고. 정확한 위치를 먼저 켜야 물을 수 있어요", "ACCESS_BACKGROUND_LOCATION", after = "ACCESS_FINE_LOCATION"),
        rt("phone_state", "전화 상태", "통화 중인지 알아 말을 멈추려고", "READ_PHONE_STATE"),
        rt("phone_numbers", "내 전화번호", "내 번호를 물으면 알려 주려고", "READ_PHONE_NUMBERS"),
        rt("call", "전화 걸기", "말로 전화를 걸려고(매번 확인)", "CALL_PHONE"),
        rt("answer", "전화 받기", "말로 전화를 받거나 끊으려고(매번 확인)", "ANSWER_PHONE_CALLS"),
        rt("call_log", "통화 기록 읽기", "\"아까 온 전화 누구야\"에 답하려고", "READ_CALL_LOG"),
        rt("call_log_w", "통화 기록 쓰기", "통화 기록을 고치려고(매번 확인)", "WRITE_CALL_LOG"),
        rt("sms_send", "문자 보내기", "말로 문자를 보내려고(매번 확인)", "SEND_SMS"),
        rt("sms_read", "문자 읽기", "온 문자를 읽어 주려고", "READ_SMS"),
        rt("sms_receive", "문자 받기 알림", "새 문자가 오면 알려 주려고", "RECEIVE_SMS"),
        rt("mms_receive", "멀티미디어 문자 받기", "사진 문자가 오면 알려 주려고", "RECEIVE_MMS"),
        rt("photos", "사진", "\"어제 찍은 사진 보여 줘\"에 답하려고", "READ_MEDIA_IMAGES", 33),
        rt("videos", "동영상", "동영상을 찾아 주려고", "READ_MEDIA_VIDEO", 33),
        rt("audio", "음악·녹음", "음악과 녹음을 찾아 주려고", "READ_MEDIA_AUDIO", 33),
        rt("photos_some", "고른 사진만", "모두 대신 고른 사진만 허락할 때", "READ_MEDIA_VISUAL_USER_SELECTED", 34),
        rt("media_loc", "사진 찍은 곳", "사진에 담긴 장소를 읽으려고", "ACCESS_MEDIA_LOCATION"),
        rt("activity", "걷기·움직임", "걷는 중인지 알아 짧게 말하려고", "ACTIVITY_RECOGNITION"),
        rt("sensors", "몸 센서", "워치의 심박 같은 값을 읽으려고", "BODY_SENSORS"),
        rt("bt_connect", "블루투스 연결", "이어폰·워치에 연결하려고", "BLUETOOTH_CONNECT"),
        rt("bt_scan", "블루투스 찾기", "근처 블루투스 기기를 찾으려고", "BLUETOOTH_SCAN"),
        rt("wifi_near", "근처 와이파이 기기", "근처 기기를 찾으려고", "NEARBY_WIFI_DEVICES", 33),
        rt("uwb", "초광대역 거리", "가까운 기기까지 거리를 재려고", "UWB_RANGING"),
        // special access (one settings page each)
        Item("control", "휴대폰 조종(접근성)", "다른 앱 화면을 읽고 단추를 대신 누르려고. 돈·문자·전화·지우기는 매번 물어요", Kind.ACCESSIBILITY, "android.settings.ACCESSIBILITY_SETTINGS"),
        Item("restricted", "제한된 설정 허용", "조종 켜는 칸이 흐리게 막혀 있을 때만: 앱 정보 > ⋮ > 제한된 설정 허용", Kind.RESTRICTED, "android.settings.APPLICATION_DETAILS_SETTINGS"),
        Item("battery", "배터리 최적화 제외", "라이브 대화가 화면을 끈 뒤 끊기면 목록에서 이 앱을 골라 주세요", Kind.BATTERY, "android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS"),
        sp("overlay", "다른 앱 위에 그리기", "다른 앱을 쓰는 중에도 빛을 작게 띄우려고", "action.MANAGE_OVERLAY_PERMISSION", "SYSTEM_ALERT_WINDOW"),
        sp("write", "시스템 설정 바꾸기", "말로 밝기와 화면 꺼짐 시간을 바꾸려고", "action.MANAGE_WRITE_SETTINGS", "WRITE_SETTINGS"),
        sp("listener", "알림 읽기", "들어온 알림을 읽어 주려고", "ACTION_NOTIFICATION_LISTENER_SETTINGS", null, pkg = false),
        sp("usage", "사용 기록", "어떤 앱을 얼마나 썼는지 말해 주려고", "USAGE_ACCESS_SETTINGS", "PACKAGE_USAGE_STATS", pkg = false),
        sp("files", "모든 파일", "총괄이 휴대폰 파일을 찾고 열고 정리하려고(옮기기·지우기는 매번 물어요)", "MANAGE_APP_ALL_FILES_ACCESS_PERMISSION", "MANAGE_EXTERNAL_STORAGE"),
        sp("alarm", "정확한 알람", "정해진 시각에 정확히 알려 주려고", "REQUEST_SCHEDULE_EXACT_ALARM", "SCHEDULE_EXACT_ALARM"),
        sp("dnd", "방해 금지 바꾸기", "말로 방해 금지를 켜고 끄려고", "NOTIFICATION_POLICY_ACCESS_SETTINGS", "ACCESS_NOTIFICATION_POLICY", pkg = false),
        sp("install", "출처 모를 앱 설치", "이 앱의 새 판을 깔 때(설치는 늘 휴대폰이 다시 물어요)", "MANAGE_UNKNOWN_APP_SOURCES", "REQUEST_INSTALL_PACKAGES"),
        sp("fullscreen", "전체 화면 알림", "중요한 알림을 잠금 화면에 크게 띄우려고", "MANAGE_APP_USE_FULL_SCREEN_INTENT", "USE_FULL_SCREEN_INTENT", 34),
        // computer only
        Item("secure", "보안 설정 쓰기", "컴퓨터로만 켤 수 있음. 켜면 말로 휴대폰 움직임 효과(애니메이션)를 줄이거나 되돌려요", Kind.ADB, permission = P + "WRITE_SECURE_SETTINGS"),
        Item("logs", "기기 기록 읽기", "컴퓨터로만 켤 수 있음. 켜면 앱이 꺼진 까닭을 더 자세히 봐요(다른 앱 기록도 섞여 지금은 읽지 않아요)", Kind.ADB, permission = P + "READ_LOGS"),
        // not built (said plainly)
        Item("assistant", "기본 어시스턴트", "그 자리에 들어갈 자격(음성 상호작용 서비스)을 아직 만들지 않았어요", Kind.NOT_BUILT),
        Item("admin", "기기 관리자", "안드로이드 9부터 낡은 길이라 쓰지 않아요", Kind.NOT_BUILT),
    )

    /** The runtime permissions to ask now on [sdk], given which are already [granted]; "after" ones only once their first one is in. */
    fun toAsk(sdk: Int, granted: Set<String>): List<String> = ALL.filter { it.kind == Kind.RUNTIME && it.minSdk <= sdk }
        .mapNotNull { it.permission }.filter { it !in granted }
        .filter { p -> val after = ALL.first { it.permission == p }.after; after == null || after in granted }

    /** The settings pages to walk through, in order, on [sdk]. */
    fun pages(sdk: Int): List<Item> = ALL.filter { it.minSdk <= sdk && (it.kind == Kind.SPECIAL || it.kind == Kind.ACCESSIBILITY || it.kind == Kind.BATTERY) }

    /** Items whose state can be read (counted in "N개 중 M개 켜짐"). */
    fun counted(sdk: Int): List<Item> = ALL.filter { it.minSdk <= sdk && it.kind != Kind.RESTRICTED && it.kind != Kind.NOT_BUILT }

    fun count(sdk: Int, on: (Item) -> Boolean?): String {
        val all = counted(sdk)
        return "${all.size}개 중 ${all.count { on(it) == true }}개 켜짐"
    }

    /** What a turned-on item lets the in-app 총괄 do (only items some tool uses). */
    private val DOES = mapOf(
        "mic" to "hear the user", "camera" to "see camera pictures the user shares",
        "control" to "read other apps' screens and press buttons (phone control; money, messages, calls, deleting and locking are confirmed each time)",
        "write" to "change screen brightness and screen-off time (set_setting phone_brightness, phone_screen_timeout)",
        "secure" to "change the phone's animation speed (set_setting phone_animations)",
        "files" to "work with the phone's files (file tools)",
        "calendar" to "read the phone calendar (read_calendar, read-only)",
        "contacts" to "find a contact's number for the call helper",
        "call" to "place a call for the call helper after the user confirms",
    )

    /**
     * 3.8: the system prompt part that says, fresh every turn, which permissions are
     * on and what they let the model do, so it uses them instead of saying it cannot — and which are off, so it can tell the
     * user which row of 권한 한눈에 to turn on (or the computer-only route). Pure.
     */
    fun prompt(sdk: Int, on: (Item) -> Boolean?): String {
        val items = counted(sdk)
        val yes = items.filter { on(it) == true }; val no = items.filter { on(it) != true }
        val can = yes.mapNotNull { DOES[it.key] }
        return "\n\n<phone_access>Checked just now on this phone (${count(sdk, on)}). On: " + (yes.joinToString(", ") { it.name }.ifEmpty { "nothing" }) +
            ". Off: " + (no.joinToString(", ") { it.name + if (it.kind == Kind.ADB) "(computer only)" else "" }.ifEmpty { "nothing" }) +
            ". With what is on you can: " + (can.joinToString("; ").ifEmpty { "talk only" }) +
            ". Use these; never say you cannot do something they allow. For something that needs an item that is off, say which item to " +
            "turn on in 설정 > 다른 일 > 권한 한눈에 (computer-only items: the owner runs the grant script from their computer). " +
            "Money, sending messages, calls and deleting are still confirmed by the user each time.</phone_access>"
    }

    /** The command the owner runs on their own computer for a computer-only item. */
    fun adbLine(i: Item, pkg: String = "local.underline.phoneai"): String? = if (i.kind == Kind.ADB) "adb shell pm grant $pkg ${i.permission}" else null

    /** One line per item for the screen: name · state. Pure. */
    fun line(i: Item, on: Boolean?): String = i.name + " · " + when {
        i.kind == Kind.NOT_BUILT -> "아직 없음"
        i.kind == Kind.ADB && on != true -> "컴퓨터로만 켤 수 있음"
        on == null -> "누르면 설정 화면"
        on -> "켜짐"
        else -> "꺼짐"
    } + if (!i.used && i.kind != Kind.NOT_BUILT) " · 아직 쓰는 곳 없음" else ""
}
