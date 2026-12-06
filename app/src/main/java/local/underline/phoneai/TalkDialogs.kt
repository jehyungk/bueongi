package local.underline.phoneai

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Dialogs of the talk screen, moved out of TalkActivity in 3.2. The Material 3 look comes from the
 *  dialog theme (values/themes.xml "M3Dialog") and Ui.m3 for the supporting text. */
object TalkDialogs {
    /** "성격 조절" (personality): four sliders. Saved when 저장 (or 처음대로) is pressed; 닫기 or back throws the moves away. The next
     *  answer after saving uses them.
     *  Material 3 look and TalkBack. Each slider is a Material 3 slider (Ui.slider: 16dp track, 4x44dp
     *  handle, in a 48dp touch target); its name sits on the left with the word for its value on the right (title medium /
     *  body medium). TalkBack hears the slider's name and the word ("솔직함, 보통") instead of a percentage: the SeekBar's
     *  state description (ProgressBar uses it in place of the percent from Android 11). The two visible words are left out
     *  for screen readers so they are not read twice (Android "Principles for improving app accessibility (Views)":
     *  elements only for visual appearance get importantForAccessibility "no"). */
    fun persona(a: Activity) {
        val p = Persona.load(a)
        val names = arrayOf("솔직함", "농담", "말 길이", "조심성")
        val vals = intArrayOf(p.candour, p.humour, p.length, p.discretion)
        // M3 dialogs spec: "Padding between title and body 16dp", sides 24dp
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(Ui.dp(a, 24), Ui.dp(a, 16), Ui.dp(a, 24), 0) }
        for (k in 0..3) {
            val value = TextView(a).apply {
                text = Persona.word(k, vals[k]); Ui.type(this, Ui.Type.BODY_MEDIUM); setTextColor(a.getColor(R.color.on_surface_var))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val row = Ui.rowOf(a).apply {
                addView(TextView(a).apply {
                    text = names[k]; Ui.type(this, Ui.Type.TITLE_MEDIUM); setTextColor(a.getColor(R.color.on_surface))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(value)
            }
            val bar = Ui.slider(a, vals[k]).apply {
                contentDescription = names[k]
                stateDescription = Persona.word(k, vals[k])
                setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: android.widget.SeekBar?, v: Int, fromUser: Boolean) {
                        vals[k] = v; val w = Persona.word(k, v); value.text = w; stateDescription = w
                    }
                    override fun onStartTrackingTouch(s: android.widget.SeekBar?) {}
                    override fun onStopTrackingTouch(s: android.widget.SeekBar?) {}
                })
            }
            box.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(a, if (k == 0) 0 else 8) })
            // "touch target size, of at least 48dpx48dp" (Android accessibility guide)
            box.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(a, 48)))
        }
        box.addView(TextView(a).apply {
            text = "어느 칸이든 거짓말은 하지 않아요. 솔직함은 말투만 바꿔요."
            Ui.type(this, Ui.Type.BODY_MEDIUM); setTextColor(a.getColor(R.color.on_surface_var))
            setPadding(0, Ui.dp(a, 8), 0, 0)
        })
        AlertDialog.Builder(a).setTitle("성격 조절").setView(box)
            .setPositiveButton("저장") { _, _ -> Persona.save(a, Persona(vals[0], vals[1], vals[2], vals[3])) }
            .setNeutralButton("처음대로") { _, _ -> Persona.save(a, Persona.DEFAULT) }
            .setNegativeButton("닫기", null).show()
    }

    /**
     * The "설정" group of the shortened more menu. Each group has a heading that TalkBack can jump to
     * (Android Views principles: "set the element's android:accessibilityHeading attribute to true") and rows of at
     * least 48dp (Material 3 baseline menu "List item height 48dp"); a tap closes this list and runs the row.
     */
    fun settings(a: Activity, groups: List<Pair<String, List<Pair<String, () -> Unit>>>>) {
        lateinit var dlg: android.app.AlertDialog
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 8)) }
        groups.forEachIndexed { gi, (name, rows) ->
            col.addView(TextView(a).apply {
                text = name; Ui.type(this, Ui.Type.TITLE_SMALL); setTextColor(a.getColor(R.color.primary_text))
                isAccessibilityHeading = true
                setPadding(Ui.dp(a, 24), Ui.dp(a, if (gi == 0) 12 else 16), Ui.dp(a, 24), Ui.dp(a, 4))   // first: title to body 16dp with the 4dp above
            })
            rows.forEach { (label, run) ->
                col.addView(TextView(a).apply {
                    text = label; Ui.type(this, Ui.Type.BODY_LARGE); setTextColor(a.getColor(R.color.on_surface))
                    minHeight = Ui.dp(a, 48); gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(Ui.dp(a, 24), 0, Ui.dp(a, 24), 0)
                    background = Ui.ripple(a)
                    isClickable = true; isFocusable = true
                    setOnClickListener { dlg.dismiss(); run() }
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
        }
        dlg = AlertDialog.Builder(a).setTitle("설정").setView(android.widget.ScrollView(a).apply { addView(col) })
            .setNegativeButton("닫기", null).show()
    }

    /** 3.1: the month's spend and a cap the person can change (Meter.setCapUsd), as on the usage screen. */
    fun usage(a: Activity, said: (String) -> Unit) {
        val m = Meter(a)
        val cap = EditText(a).apply {
            hint = "한 달 한도(달러), 지금 ${"%.2f".format(m.capMicros() / 1_000_000.0)}"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            contentDescription = "한 달 한도 달러"
        }
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(a, 24), Ui.dp(a, 8), Ui.dp(a, 24), 0)
            addView(TextView(a).apply {
                text = m.line() + "\n\n요금제 사용량은 클로드 앱의 설정 > 사용량에서 봐요."
                Ui.type(this, Ui.Type.BODY_MEDIUM); setTextColor(a.getColor(R.color.on_surface_var))   // dialog supporting text
            })
            addView(cap)
        }
        AlertDialog.Builder(a).setTitle("사용량").setView(box)
            .setPositiveButton("한도 저장") { _, _ ->
                val v = cap.text.toString().toDoubleOrNull()
                if (v == null || v < 0) said("한도는 숫자로 적어 주세요.")
                else { m.setCapUsd(v); said("한도를 ${Pricing.usd(m.capMicros())}로 저장했어요.") }
            }
            .setNegativeButton("닫기", null).show()
    }

    /**
     * 3.1 permission rationale: say why before the system asks, with a way to say no.
     * "Request runtime permissions", https://developer.android.com/training/permissions/requesting: "It is a good idea to
     * explain to the user why your app wants the permissions before you call `requestPermissions()`." and "Always provide
     * the option to cancel an educational UI flow". After two refusals the system no longer shows its dialog, so then the
     * app's settings page is offered instead.
     */
    fun why(a: Activity, perm: String, title: String, reason: String, ask: () -> Unit, no: () -> Unit) {
        val prefs = a.getSharedPreferences("perm", Context.MODE_PRIVATE)
        val askedBefore = prefs.getBoolean(perm, false)
        val blocked = askedBefore && !a.shouldShowRequestPermissionRationale(perm)
        AlertDialog.Builder(a).setTitle(title)
            .setMessage(reason + if (blocked) "\n\n전에 두 번 거절해서 휴대폰이 다시 묻지 않아요. 앱 설정에서 직접 켜 주세요." else "")
            .setPositiveButton(if (blocked) "앱 설정 열기" else "허락하러 가기") { _, _ ->
                if (blocked) a.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.packageName, null)))
                else { prefs.edit().putBoolean(perm, true).apply(); ask() }
            }
            .setNegativeButton("괜찮아요") { _, _ -> no() }
            .setOnCancelListener { no() }
            .show().let(Ui::m3)
    }


    /**
     * 3.6: why phone control is not running and the way to turn it on, on one card.
     * Steps for a blocked accessibility switch from Google's Android Help "Learn about restricted settings"
     * (support.google.com/android/answer/12623953, read 2026-11-30): "some device settings may be restricted when you
     * install an app"; Settings → Apps → the app → More (⋮) → "Allow restricted settings" → follow the screen;
     * "Some of these steps work only on Android 13 and up." That page does not say which install ways are affected, and
     * Samsung's menu names may differ (not verified).
     */
    fun controlHelp(a: Activity, turnedOnNotRunning: Boolean) {
        val msg = if (turnedOnNotRunning)
            "설정에서는 켜져 있는데 아직 이어지지 않았어요.\n\n접근성 설정에서 ‘부엉이 조종’을 한 번 껐다가 다시 켜 주세요."
        else
            "휴대폰 조종은 접근성 설정에서 ‘부엉이 조종’을 직접 켜야 해요. 켜면 이 앱이 다른 앱 화면을 읽고 단추를 대신 눌러요. 돈·문자·전화·지우기는 매번 물어보고, 비밀번호 칸은 만지지 않아요.\n\n" +
            "켜는 칸이 흐리게 막혀 있으면(안드로이드 13 이상의 ‘제한된 설정’):\n" +
            "1. 아래 ‘앱 정보 열기’를 눌러요.\n2. 오른쪽 위 ⋮(더 보기)를 눌러요.\n3. ‘제한된 설정 허용’을 누르고 화면 안내를 따라요.\n4. 다시 ‘접근성 설정 열기’에서 켜요.\n\n" +
            "구글 안내는 믿는 앱일 때만 허용하라고 해요. 삼성 휴대폰은 메뉴 이름이 조금 다를 수 있어요."
        AlertDialog.Builder(a).setTitle("휴대폰 조종 켜기").setMessage(msg)
            .setPositiveButton("접근성 설정 열기") { _, _ -> a.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            .setNeutralButton("앱 정보 열기") { _, _ -> a.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.packageName, null))) }
            .setNegativeButton("닫기", null).show().let(Ui::m3)
    }

    /**
     * 3.7: the person's own GitHub key that can only READ this one repository. GitHub's own advice:
     * "Treat your access tokens like passwords" → kept only on this phone with the
     * Android Keystore (KeyBox; Android "Keystore system": "the key material remaining non-exportable"), never shown again,
     * sent only to api.github.com (GitHubReader).
     */
    fun githubKey(a: Activity, save: (String) -> Unit) {
        val e = EditText(a).apply {
            hint = "github_pat_… (이 저장소 하나, 읽기만)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
        }
        AlertDialog.Builder(a).setTitle("깃허브 읽기 열쇠")
            .setMessage("총괄과 같은 규칙을 읽으려고 써요. 깃허브에서 이 저장소 하나만, 내용 읽기만 되는 열쇠를 만들어 붙여 넣어요. 이 휴대폰 안에만 잠가 두고, 쓰기는 하지 않아요.")
            .setView(e)
            .setPositiveButton("저장") { _, _ -> val k = e.text.toString().trim(); if (k.length >= 20 && k.none { it.isWhitespace() }) save(k) }
            .setNegativeButton("닫기", null).show().let(Ui::m3)
    }

    /** 3.7 add-on 2: a small field for something the person types once and the phone keeps locked (KeyBox). */
    fun secret(a: Activity, title: String, why: String, hint: String, hidden: Boolean = true, save: (String) -> Unit) {
        val e = EditText(a).apply {
            this.hint = hint
            inputType = InputType.TYPE_CLASS_TEXT or (if (hidden) InputType.TYPE_TEXT_VARIATION_PASSWORD else 0)
            importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
        }
        AlertDialog.Builder(a).setTitle(title).setMessage(why).setView(e)
            .setPositiveButton("저장") { _, _ -> val k = e.text.toString().trim(); if (k.isNotEmpty() && k.none { it.isWhitespace() }) save(k) }
            .setNegativeButton("닫기", null).show().let(Ui::m3)
    }
}
