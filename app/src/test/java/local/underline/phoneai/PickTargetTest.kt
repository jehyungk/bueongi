package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 3.2: which button the phone presses, and which buttons now need a confirm tap. */
class PickTargetTest {
    @Test fun exactWinsOverPartial() = assertEquals(1, Control.pickTarget(listOf("보내기 예약", "보내기", "다시 보내기"), "보내기"))
    @Test fun spacesAndCaseIgnored() = assertEquals(0, Control.pickTarget(listOf("Sign In"), "sign in"))
    @Test fun onePartialIsOk() = assertEquals(0, Control.pickTarget(listOf("사진 보관함 열기", "설정"), "보관함"))
    @Test fun severalPartialsRefuse() = assertNull(Control.pickTarget(listOf("구독 시작", "구독 해지"), "구독"))
    @Test fun nothingOrBlank() { assertNull(Control.pickTarget(listOf("설정"), "결제")); assertNull(Control.pickTarget(listOf("설정"), " ")) }
    @Test fun commitButtonsNeedATap() {
        listOf("구독하기", "약관에 동의", "회원 가입", "확인", "해지", "Confirm").forEach { assertTrue(it, Control.sensitive(it)) }
        listOf("구독하기", "동의합니다", "확인").forEach { assertTrue(it, MultiStep.sensitive(it)) }
    }
}
