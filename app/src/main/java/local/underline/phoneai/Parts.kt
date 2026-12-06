package local.underline.phoneai

/** One part of the phone AI plan: what it will do, what permission it needs, what is blocked. */
data class Part(
    val name: String,
    val does: List<String>,
    val needs: List<String>,
    val blocked: List<String>,
    /** When we ask and what we say first (permissions guide: ask in context, explain why, allow cancel). */
    val ask: String,
    /** What still works if the person says no (permissions guide: "gracefully degrade"). */
    val ifDenied: String,
)

/**
 * The six parts. Official guide page behind each part (read 2026-11-28):
 *  전화: https://developer.android.com/guide/components/intents-common ("Initiate a phone call"),
 *        https://developer.android.com/reference/android/telecom/InCallService,
 *        https://developer.android.com/reference/android/media/MediaRecorder.AudioSource (call audio is system-only),
 *        https://support.google.com/googleplay/android-developer/answer/10208820 (Call Log policy)
 *  카메라: https://developer.android.com/media/camera/camerax, https://developer.android.com/training/permissions/requesting,
 *        https://platform.claude.com/docs/en/build-with-claude/vision (image limits)
 *  지도: https://cloud.google.com/maps-platform/terms ("(e) No Use With Non-Google Maps"),
 *        https://developers.google.com/maps/documentation/tile/policies; Naver terms body: 확인 안 됨
 *  통역: https://www.samsung.com/us/galaxy-ai/, https://developer.android.com/reference/android/speech/SpeechRecognizer
 *  휴대폰 조종: https://developer.android.com/guide/topics/ui/accessibility/service,
 *        https://support.google.com/googleplay/android-developer/answer/10964491,
 *        https://platform.claude.com/docs/en/agents-and-tools/tool-use/computer-use-tool
 *  할 일 비서: https://developer.android.com/training/data-storage/shared/documents-files ("doesn't require any system permissions"),
 *        https://developer.android.com/identity/providers/calendar-provider (READ_CALENDAR to read calendar data),
 *        https://platform.claude.com/docs/en/manage-claude/authentication, https://www.anthropic.com/legal/aup
 *  ask/ifDenied: https://developer.android.com/training/permissions/requesting — "Ask for a permission in context",
 *        "Always provide the option to cancel an educational UI flow", "gracefully degrade your app"
 */
val PARTS = listOf(
    Part("할 일 비서",
        listOf("0.2: 달력(.ics)·메모 글 파일을 고르면 할 일을 '제안'만 함(tools/task_helper와 같은 규칙)", "보내기·결제·달력 바꾸기는 사람이 직접"),
        listOf("파일 고르기 창으로 사람이 고른 파일만: 시스템 권한 필요 없음", "달력 앱 바로 읽기(READ_CALENDAR) — 나중, 그때 물음"),
        listOf("메일(.eml) 읽기와 답장 여부 보기는 아직 안 옮김", "남과 말할 땐 인공지능임을 밝힘"),
        "파일 고르기는 허락이 필요 없음. 달력을 바로 읽을 때만 ‘다가오는 일정을 보려면 달력이 필요해요’를 먼저 보이고, 취소도 둠",
        "사람이 고른 파일만 읽음"),
    Part("전화",
        listOf("전화 앱 화면을 여는 단추(번호만 채움, 거는 건 사람)", "걸려 온 전화 가리기 — 나중"),
        listOf("기본 전화 앱 또는 전화 가리기 역할: 사람 동의", "통화 기록 권한: 플레이에서는 기본 전화 앱만"),
        listOf("통화 소리 녹음·듣기: 시스템 전용 권한", "긴급 전화는 원래 전화 앱이 맡음"),
        "전화 앱 화면 단추는 허락이 필요 없음. 전화 가리기를 켤 때만 ‘모르는 번호를 먼저 걸러 드릴까요?’라고 묻고 역할을 요청",
        "가리기 없이 전화 앱 화면 단추만 씀"),
    Part("카메라",
        listOf("0.2: 단추를 누른 순간 한 장만 클로드에게 보내 무엇이 보이는지 한국어로 듣기", "사진은 남기지 않음"),
        listOf("카메라 허락(이번만 허용 있음)", "켜지면 화면에 표시"),
        listOf("내 클로드 열쇠가 있어야 말함(설정에서 한 번 넣음, 휴대폰 안에만 잠금)", "클로드로 보낼 사진: 10MB, 8000×8000 이하"),
        "카메라 단추를 처음 누를 때 ‘보이는 것을 물어보려면 카메라가 필요해요’를 먼저 보이고, 취소도 둠",
        "카메라 없이 다른 칸만 씀"),
    Part("지도",
        listOf("네이버 지도 앱 열기", "구글 어스 열기", "두 지도를 한 화면에 섞지 않음"),
        listOf("위치 허락 — 나중"),
        listOf("구글 약관: 구글 아닌 지도와 같이·가까이 쓰지 않기", "네이버 약관 본문 확인 안 됨"),
        "지도 단추는 각 회사 앱을 여는 것이라 허락 없음. 내 위치를 쓸 때만 그때 물음",
        "위치 없이 장소 이름으로 찾기"),
    Part("통역",
        listOf("한국어와 상대 말을 소리로 주고받음", "인터넷 있으면 클로드가 번역", "없으면 휴대폰 안에서 알아듣고 번역", "큰 글로 상대에게 보여 주기"),
        listOf("마이크 허락(말하기 단추를 누를 때)", "인터넷 없이 쓰려면 와이파이에서 말 꾸러미를 한 번 받음"),
        listOf("갤럭시 통역을 다른 앱이 부르는 길: 확인 안 됨", "전화 통화 중 통역은 안드로이드가 막음"),
        "말하기 단추를 처음 누를 때 ‘말을 알아들으려면 마이크가 필요해요’를 먼저 보이고, 취소도 둠",
        "글 문장 바꾸기만 씀"),
    Part("휴대폰 조종",
        listOf("인공지능은 제안만", "사람이 누를 때 미리 적은 순서대로"),
        listOf("접근성 서비스: 사람이 설정에서 켬", "앱 안에서 알리고 동의"),
        listOf("플레이: 인공지능이 스스로 계획·실행 금지"),
        "사람이 순서를 고른 뒤에만 ‘설정에서 직접 켜 주세요’ 안내와 하는 일을 앱 안에서 먼저 보이고 동의 받음",
        "제안만 보여 주고 사람이 직접 누름"),
)

/** Offline phrase table for the interpreter sketch (our own text, no service call). */
val PHRASES = mapOf(
    "화장실이 어디예요?" to "Where is the restroom?",
    "이거 얼마예요?" to "How much is this?",
    "도와주세요" to "Please help me.",
)

/** Text shown for one part. Kept as a pure function so it can be unit-tested without a device. */
fun describe(p: Part): String = buildString {
    appendLine(p.name)
    appendLine("할 일"); p.does.forEach { appendLine(" • $it") }
    appendLine("필요한 허락"); p.needs.forEach { appendLine(" • $it") }
    appendLine("막힌 것"); p.blocked.forEach { appendLine(" • $it") }
    appendLine("언제·어떻게 묻나"); appendLine(" • ${p.ask}")
    appendLine("싫다고 하면"); appendLine(" • ${p.ifDenied}")
}
