# 부엉이 (Bueongi)

말로 휴대폰을 다루는 안드로이드 비서입니다. 클로드(Claude)로 생각하고, 일레븐랩스(ElevenLabs)로 말합니다.
아직 만드는 중이며, 제 휴대폰에서만 시험했습니다.

## 할 수 있는 것
- "부엉아" 하고 부른 뒤 말로 묻고 시키기 (부엉이가 말하는 중에 끼어들면 멈춤)
- 카메라로 비춘 것을 보고 짧게 설명하기
- 한국어와 다른 나라 말 사이 통역 (인터넷이 없어도 내려받은 말은 통역)
- 한 문장을 듣고 그 일에 맞는 지도 앱 하나 열기
- 휴대폰 달력 읽기 (읽기만)
- 가게에 대신 전화해 묻기 (확인을 한 번 눌러야 걸고, 먼저 AI라고 밝힘)
- 손쉬운 사용(접근성) 기능으로 휴대폰 조작 (사용자가 설정에서 직접 켜야 함)
- 말할 때와 들을 때 모양이 바뀌는 빛 알갱이 화면

## 안전
- API 키는 이 저장소에 없습니다. 앱 설정에서 직접 넣으면 안드로이드 키스토어로 암호화해 그 휴대폰에만 둡니다.
- 결제·주문·예약처럼 되돌리기 어려운 마지막 단계는 사람이 직접 누릅니다.

## 실행
1. Android Studio에서 이 폴더를 엽니다.
2. `app`을 안드로이드 12 이상(API 31+) 휴대폰이나 에뮬레이터에서 실행합니다.

## 폴더
- `app/src/main` — 앱 코드(Kotlin)와 화면 자원
- `app/src/test` — 단위 시험
- `icon/` — 앱 아이콘을 그리는 파이썬 스크립트

---

**English.** Bueongi ("owl") is a voice-first Android assistant built with Claude (thinking) and ElevenLabs (voice).
Work in progress, tested only on my own phone. No API keys are stored in this repository: keys are typed in the app
and kept encrypted with the Android Keystore. All rights reserved.
