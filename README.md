# 닥틸(Dactyl) — v0.1.1 파일럿

안드로이드 폰 화면을 AI가 읽고, 말한 명령을 대신 조작해 주는 **개인용 폰 조작 비서**의 첫 파일럿 APK입니다.
시안 `deliverables/mockup_phone_use_app.png`와 설계 문서 `deliverables/2026-12-27_안드로이드-화면조작-오픈소스-비교-및-설계.md`를 바탕으로 만든 독립 프로젝트입니다.

| 항목 | 값 |
|---|---|
| 패키지 | `com.danmuji.dactyl` |
| 앱 이름 | 닥틸 |
| 버전 | `0.1.1` (versionCode 2) |
| 최소 / 대상 SDK | Android 11 (API 30) / Android 14 (API 34) |
| 언어·의존성 | 순수 Java 17 + Android SDK만 (외부 라이브러리 0 — JSON 파서도 자체 구현) |
| 권한 | `INTERNET`, `REQUEST_INSTALL_PACKAGES` (+ 접근성 서비스 바인딩) |
| 저장소 | https://github.com/picklejiwon/dactyl (public) |
| 인앱 업데이트 주소 | https://raw.githubusercontent.com/picklejiwon/dactyl/main/updates/version.json |
| APK | `deliverables/dactyl-v0.1.1.apk` (고정 서명 키 — v0.1.0과 같은 인증서, v2 서명 검증됨) |
| APK 크기 · SHA-256 | 248,874 bytes · `c2863090583b5c3c44e84497e5a6056a7459517c4e07b018d09a32ced7e9f8bd` |
| 검증 | 단위 테스트 175개 통과 · `lintDebug` 0 errors(경고 49) · `apksigner verify` · `aapt2 dump badging` 확인 |

---

## 1. 설치 (실기기에서 한 번)

1. **삼성 Auto Blocker 끄기** — 신형 갤럭시는 기본 켜짐. `설정 → 보안 및 개인정보 보호 → Auto Blocker`를 잠시 끕니다. (설치 후 다시 켜기)
2. APK를 폰으로 옮겨(카톡 '내게 보내기', 메일 첨부 등) 열고 **이 출처 허용 → 설치**.
   - Google Play Protect가 "App blocked"로 막으면: Play 스토어 → 프로필 → Play Protect → ⚙ → **'Play Protect로 앱 검사'를 잠시 끄고 설치 → 바로 다시 켜기**.
   - adb가 있으면 `adb install -r dactyl-v0.1.1.apk`가 가장 깔끔합니다.
3. **보안 폴더가 아니라 메인 프로필(일반 앱 서랍)에 설치**합니다. 보안 폴더 안의 앱은 밖에서 조작할 수 없습니다.
4. 앱 이름은 **닥틸**입니다.

---

## 2. Android 13+ '제한된 설정'과 접근성 켜기 (3단계)

APK로 직접 설치한 앱은 Android 13 이상에서 접근성 스위치가 회색으로 잠깁니다. 앱 첫 화면의 상단 배지(접근성 서비스·오버레이)를 누르면 아래 안내가 다시 뜹니다.

1. `설정 → 앱 → 닥틸 → 오른쪽 위 ⋮ → '제한된 설정 허용'`을 켭니다. (접근성 스위치가 회색으로 잠겨 있을 때만 필요)
2. `설정 → 접근성 → 설치된 앱(또는 다운로드한 서비스) → 닥틸 → '사용'`을 켭니다.
3. 앱으로 돌아와 상단 배지 두 개가 초록색인지 확인합니다.
   - `● 접근성 서비스 켜짐` + `● 오버레이 표시 켜짐`
   - 오버레이는 접근성 서비스가 그리는 `TYPE_ACCESSIBILITY_OVERLAY`라서 **별도 '화면 위 표시' 권한이 필요 없습니다.**

> Android 17의 **고급 보호(Advanced Protection)**가 켜져 있으면 검증된 접근성 도구가 아닌 앱은 접근성을 켤 수 없습니다. 꺼 둔 상태를 유지해 주세요.
> 삼성 배터리 최적화로 서비스가 잠들 수 있으니 `설정 → 배터리 → 백그라운드 사용 제한`에서 닥틸을 **절전 앱에서 제외**해 두는 것이 좋습니다.

---

## 3. AI 모델·API 키 세팅 (BYOK)

- **제공자 선택**: `Gemini` / `OpenAI` 버튼.
- **모델명**: 자동완성 후보 중 고르거나 직접 입력합니다.
  - Gemini 기본: `gemini-2.5-flash` (후보: `gemini-2.5-pro`, `gemini-2.0-flash`, `gemini-2.5-flash-lite`)
  - OpenAI 기본: `gpt-4o-mini` (후보: `gpt-4o`, `gpt-4.1-mini`, `gpt-4.1`)
- **API 키**: 입력창에 붙여넣고 **[저장]**.
  - 키는 **Android Keystore의 AES-256-GCM 키**로 암호화되어 앱 전용 저장소에 들어갑니다(`allowBackup=false`, 백업 규칙에서도 제외). 평문 파일·로그·백업에 남지 않습니다.
  - 저장 후에는 `저장됨: ••••••••••••K7Q2 · 기기 암호화 저장`처럼 **끝 4자리만 마스킹**해 보여 줍니다.
  - 제공자별로 따로 저장되며 **[지우기]**로 삭제할 수 있습니다.
- **[키 검증]**: 현재 모델로 아주 작은 텍스트 요청 1회를 보내 키·모델명이 실제로 동작하는지 확인합니다. (예: `키가 정상 동작해요 (Gemini · gemini-2.5-flash)`)
- 키는 앱 서버 없이 **선택한 제공자(Gemini 또는 OpenAI)의 HTTPS API로만** 전송됩니다. 주소는 https만 허용하며 평문 http는 차단합니다(`usesCleartextTraffic=false`).
- 참고: Gemini 무료 등급은 입력이 Google 제품 개선에 쓰일 수 있습니다. 화면에 메시지·계좌·주소가 담기므로 민감하면 유료 등급 키를 권장합니다.

---

## 4. 사용법

1. **명령 입력**: 입력창에 `알람 6:30 맞춰줘`처럼 적거나 🎤를 눌러 **한국어 음성 입력**(시스템 음성 인식기 `RecognizerIntent`, ko-KR)한 뒤 **[명령 실행]**을 누릅니다.
2. **자주 쓰는 명령 프리셋 4개**: 기본값은 `알람 6:30 맞춰줘` · `유튜브에서 '고양이 피아노' 검색해 줘` · `현재 화면 요약해 줘` · `설정에서 블루투스 켜 줘`. 누르면 명령 입력창에 들어가고, **[편집]**으로 4개를 바꿔 저장할 수 있습니다.
3. **실행 중 오버레이** (다른 앱 위에 뜸):
   - 상단 상태 알약: `● 닥틸 작업 중 · N/15단계  [■ 중지]` — **어디서든** ■ 중지로 멈춥니다.
   - 터치 직전: 탭할 좌표에 펄스 원형 마커와 `탭 (x, y)` 라벨이 잠깐 표시됩니다.
   - 위험 행동: 중앙 하단에 **승인 카드** — 위험 배지 · 사유 · `명령:` · `행동:` · `위험 라벨 · 규칙` + **[중단] / [계속 진행]** 두 버튼. 카드를 띄운 동안 에이전트는 멈춰 있습니다.
4. **최근 실행 로그**: 명령·상태(완료/중단·승인 거절/차단·직접 확인/실패)·단계 수·소요 시간·모델·결과 요약을 기기에 SQLite로 저장합니다(최근 100건). **[모두 보기]**로 20건까지 펼치고, **기록 지우기**로 삭제합니다.
   - **스크린샷 원본은 저장하지 않습니다**(메모리에서 모델로 보내고 버림).
   - 결과 요약의 긴 숫자(계좌번호·카드번호·전화번호 등 7자리 이상)는 저장 전 마스킹합니다.

---

## 5. 동작 방식 (한 명령 = 최대 15스텝 / 180초)

```
CAPTURE → THINK → GATE → ACT → VERIFY → (반복 ≤ 15) → 완료/실패/중단/차단
```

| 단계 | 하는 일 |
|---|---|
| CAPTURE | `AccessibilityService.takeScreenshot()`(최소 333ms 간격) + 접근성 노드 트리를 `TreeCompressor`로 압축: 클릭·편집·체크 가능 요소와 텍스트 요소를 `[번호] 유형 id "라벨" 속성 (중심x,중심y)` 한 줄씩. 클릭 가능한 부모에 자식 텍스트를 접고, 스크롤 가능 여부 표시, 최대 120요소. 스크린샷은 긴 변 1280px 이하 JPEG(품질 70)로 축소. |
| THINK | 시스템 프롬프트(행동 JSON 1개 + `risk` 라벨) + 이번 턴 텍스트 + 스크린샷 1장을 모델에 전송. Gemini는 0~1000 정규화 좌표, OpenAI는 전송 이미지 픽셀 좌표 → `VisionProfile`이 화면 픽셀로 변환. |
| GATE | **`Policy`가 로컬에서 최종 판정**. 아래 표. |
| ACT | 실행 직전 **현재 화면 트리 signature가 그대로인지** 다시 읽어 확인. 바뀌었으면 실행하지 않고 다음 스텝에서 다시 판단. `dispatchGesture`(탭·스와이프), `ACTION_SET_TEXT`(입력), `GLOBAL_ACTION_BACK/HOME`, `getLaunchIntentForPackage`(앱 열기), wait. |
| VERIFY | 500ms(또는 wait 시간) 뒤 다음 CAPTURE. |

### 로컬 안전 정책 `Policy` (모델 말을 그대로 믿지 않음)

| 모델이 붙인 `risk` / 상황 | 처리 |
|---|---|
| `money` (결제·송금·이체·구매·구독·포인트) | **항상 승인 카드 — 설정으로 끌 수 없음** |
| `security` (비밀번호·권한·잠금·결제수단 추가·인증서) | **항상 승인 카드 — 끌 수 없음** |
| `delete` / `send` / `change` | 설정 토글(삭제·전송·설정 변경 전 확인)이 켜져 있으면 승인 카드. 꺼져 있어도 **브라우저 등 외부 화면을 읽은 뒤**의 행동이면 **항상 확인** |
| `risk` 라벨 없음/알 수 없음 | 확인 카드 (안전한 기본값) |
| `none`인데 화면에 `결제·송금·이체·승인` / `삭제·초기화·해지·탈퇴` / `보내기·전송·게시·공유하기` 단어가 보임 | 탭·입력이면 **확인으로 상향** |
| **비밀번호 입력 필드(`isPassword`)에 입력** | **하드 차단 → 직접 하도록 넘김** |
| **OTP 감지**(`인증번호`, `OTP`, `verification code` 등) + 입력·보안 행동 | **하드 차단 → 직접 입력 안내** |
| **`FLAG_SECURE` 창** (`takeScreenshot` 오류 코드 6) | **즉시 중단** + "이 화면은 보안 창이라 볼 수 없어요" |
| Android 14+ `accessibilityDataSensitive` 뷰 조작 | **하드 차단 → 직접** |
| 잠금 화면 | 조작하지 않고 중단 |
| 금융·인증·결제 앱(은행·카드·간편결제·인증서·정부 인증 패키지 목록) | **하드 차단** (열지도, 조작하지도 않음) |
| 뒤로·홈·대기·완료·실패 | 그대로 허용 |

- 승인 카드에는 **[계속 진행] / [중단]** 두 버튼만 있고 "항상 허용"은 없습니다(이번 한 번만).
- 승인 응답이 120초 동안 없으면 자동 중단됩니다.
- 화면에 적힌 글(웹·메시지)은 지시가 아니라 데이터라고 시스템 프롬프트에 명시 + 외부 화면 열람 후 전송/결제/설정 변경 상시 확인으로 이중 방어합니다.

---

## 6. 설정 · 인앱 업데이트

- **실행 전 확인 토글**: 삭제 전 확인 / 전송 전 확인 / 설정 변경 전 확인 (기본 켜짐). 결제·보안은 끌 수 없습니다.
- **앱 업데이트**: 버전 JSON 주소 입력칸은 기본값 `https://raw.githubusercontent.com/picklejiwon/dactyl/main/updates/version.json` 으로 미리 채워져 있어 **[업데이트 확인]**만 누르면 됩니다. 다른 주소로 확인하려면 입력칸을 덮어쓰면 됩니다(빈 값으로 저장하면 다음에 다시 기본 주소).
  - `versionCode`가 현재(2)보다 높으면 새 버전 안내 → **[다운로드 및 설치]** → 앱 안에서 `getCacheDir()/updates/dactyl-latest.apk`로 직접 내려받아(브라우저 안 열림, 리다이렉트·최소 크기·ZIP 매직 검증) 시스템 설치 화면을 띄웁니다.
  - 최초 1회 `출처를 알 수 없는 앱 설치` 권한(`REQUEST_INSTALL_PACKAGES`)을 허용하면 되고, 설정에서 돌아오면 설치 화면이 자동으로 이어집니다.
  - 기존 설치본 위에 덮어쓰기 설치가 되려면 새 APK가 **같은 서명 키**로 서명돼야 합니다 — 아래 8장의 '고정 서명 키' 참고.
  - 공개 저장소에 올려 둔 실제 파일: `updates/version.json` · `updates/dactyl-latest.apk`. 예시는 `docs/version.example.json` 참고:

```json
{
  "versionCode": 2,
  "versionName": "0.1.1",
  "apkUrl": "https://raw.githubusercontent.com/picklejiwon/dactyl/main/updates/dactyl-latest.apk",
  "notes": "변경 요약 (앱이 실제로 읽어 안내 다이얼로그에 표시)",
  "changelog": "변경 요약 (기록용 — 앱은 notes를 읽는다)",
  "sha256": "APK 파일의 SHA-256 (앱은 아직 검증하지 않고 기록용)"
}
```

  - 앱이 읽는 필드는 `versionCode` · `versionName` · `apkUrl` · `notes` 네 가지이며, 나머지 필드는 무시합니다.

- **은행 앱 등 일시 중지 가이드**: 일부 은행·카드·인증서 앱은 접근성 서비스가 켜져 있으면 로그인·PIN 입력을 거부합니다. 그럴 땐 `설정 → 접근성 → 설치된 앱 → 닥틸`에서 서비스를 잠시 끄고, 다 쓰면 다시 켜세요. (설정 화면의 **[접근성 설정 열기]** 버튼)

---

## 7. 주의사항

- **개인용 파일럿입니다.** Play 스토어 정책상 접근성 API로 자율 조작하는 앱은 스토어에 올릴 수 없어 APK로만 배포합니다. 남에게 배포하기 전에는 별도 검토가 필요합니다.
- AI는 틀릴 수 있습니다. 승인 카드의 사유·금액·상을 꼭 읽고 [계속 진행]을 누르세요. 화면의 악성 문구(간접 프롬프트 인젝션)에 대비해 외부 화면 열람 후의 전송·결제·설정 변경은 항상 확인합니다.
- 모델에 보내는 것: **현재 화면 스크린샷 1장과 압축된 화면 요소 목록**, 최근 행동 요약, 명령. 스크린샷 원본은 기기에 저장하지 않습니다.
- API 키는 Keystore로 암호화되지만, 기기 잠금이 없는 상태나 루팅된 기기에서는 기기 자체 보안에 의존합니다.
- `open_app`은 런처에 나타나는 앱만 열 수 있습니다(Android 11+ 패키지 가시성).
- 이 앱은 메인 프로필 전용입니다. 보안 폴더 안 앱은 조작하지 못합니다.

---

## 8. 개발·빌드 (오프라인)

```bash
# 환경: JDK 17, Gradle 8.7, Android SDK(Platform 34, Build-tools 34.0.0), Android Gradle Plugin 8.5.2
gradle testDebugUnitTest --offline   # 단위 테스트 175개
gradle lintDebug --offline           # 0 errors (경고 49: HardcodedText 등)
gradle assembleDebug --offline       # app/build/outputs/apk/debug/app-debug.apk
```

### 고정 서명 키 (저장소에 커밋하지 않음)

- 위치: `signing/dactyl.keystore`, `signing/keystore.properties` — `.gitignore`의 `signing/`, `*.keystore`, `keystore.properties`로 제외되어 저장소에 올라가지 않습니다.
- v0.1.0 파일럿 APK를 서명한 Android debug keystore를 그대로 복사해 고정한 것이라 **v0.1.0 → v0.1.1 덮어쓰기 설치가 됩니다** (인증서 SHA-256 `386727af…0ea4f9`).
- `app/build.gradle`의 `signingConfigs.dactyl`이 이 키로 debug·release 빌드를 서명합니다. 키 파일이 없는 클론에서는 기본 debug 서명으로 떨어집니다.
- **이 키를 잃으면 기존에 설치된 닥틸 위에 인앱 업데이트 설치가 불가능**합니다(서명 불일치). 반드시 안전한 곳에 백업해 두세요.

### 인앱 업데이트 배포 순서

1. `app/build.gradle`의 `versionCode`를 +1, `versionName`을 올린다.
2. 빌드: `gradle testDebugUnitTest lintDebug assembleDebug --offline` — `UpdateManifestTest`가 `updates/version.json`·APK와 빌드 버전이 서로 맞는지 확인한다.
3. `app/build/outputs/apk/debug/app-debug.apk`를 `updates/dactyl-latest.apk`로 복사한다.
4. `updates/version.json`을 새 `versionCode`·`versionName`·`sha256`·`sizeBytes`·`notes`로 갱신한다.
5. 커밋·푸시 후 `https://raw.githubusercontent.com/picklejiwon/dactyl/main/updates/version.json` 과 `…/dactyl-latest.apk` 가 HTTP 200이고 해시가 같은지 확인한다.

### 소스 구성 (`app/src/main/java/com/danmuji/dactyl/`)

| 패키지 | 클래스 | 역할 |
|---|---|---|
| (루트) | `MainActivity` | 메인 화면: 권한 배지(3단계 안내 다이얼로그) · 모델/키(BYOK) · 명령 입력(텍스트·음성) · 프리셋 4개(편집) · 최근 로그 · 설정/업데이트 · 하단 탭 |
| | `RunBus` | 에이전트 스레드 → UI 스레드 상태 전달 |
| `agent` | `AgentLoop` | CAPTURE→THINK→GATE→ACT→VERIFY 상태기계 (15스텝/180초/승인 120초) — 순수 자바 |
| | `Policy`, `PolicyContext` | 로컬 최종 판정(위 표) — 순수 자바 |
| | `Action` | 모델 JSON 행동 파싱(tap/swipe/type/back/home/open_app/wait/done/fail + risk) |
| | `TreeCompressor`, `UiNode` | 접근성 트리 압축·중심 좌표·signature |
| | `VisionProfile` | 모델별 좌표(0~1000 정규화 ↔ 이미지 픽셀 → 화면 픽셀) |
| | `Prompt` | 시스템 프롬프트 + 턴 텍스트 |
| | `Capture`, `ApprovalCard`, `ConfirmQueue`, `RunRequest`, `RunResult`, `DeviceController` | 데이터·승인 대기·기기 인터페이스 |
| `model` | `GeminiClient`, `OpenAiClient`, `Http`, `ModelErrors`, `ModelRequest`, `ModelClient`, `ModelException` | `HttpURLConnection` REST. Gemini `x-goog-api-key` 헤더·`generateContent`, OpenAI `Authorization: Bearer`·`chat/completions` |
| `service` | `DactylAccessibilityService` | `takeScreenshot`(333ms 간격·보안창 코드 6 즉시 중단)·`dispatchGesture`·`ACTION_SET_TEXT`·전역 동작·앱 실행·화면 변화 재확인 |
| | `TreeReader` | `AccessibilityNodeInfo` → `UiNode` (비밀번호·민감 뷰 포함) |
| | `OverlayController` | `TYPE_ACCESSIBILITY_OVERLAY`: 상태 알약+중지 · 터치 마커 · 승인 카드 · 안내 |
| `store` | `KeyVault` | Android Keystore AES-GCM 암호화 + 마스킹 |
| | `RunStore` | SQLite 실행 로그(최근 100건, 스크린샷 미저장, 숫자 마스킹) |
| | `AppSettings` | SharedPreferences 설정·프리셋·토글·버전 URL |
| `update` | `ApkFileProvider`, `ApkProviderPaths`, `UpdateDownloader`, `UpdateInfo`, `UpdateFlow` | 인앱 업데이트(버전 JSON → 앱 내 다운로드 → 설치 화면) |
| `util` | `JsonParser`, `Redactor`, `RunFormat` | 의존성 없는 JSON 파서 · 숫자 마스킹 · 로그 서식 |

### 단위 테스트 (JVM, 175개 전부 통과)

| 테스트 | 개수 | 내용 |
|---|---|---|
| `JsonParserTest` | 14 | 파싱·이스케이프·유니코드·숫자·오류·코드 펜스에서 객체 추출 |
| `ActionTest` | 16 | 9개 행동 파싱·검증·기본값·좌표·패키지명 검증 |
| `PolicyTest` | 22 | money/security 상시 확인, 토글, 외부 화면 후 상시 확인, 키워드 상향, 비밀번호·OTP·민감 뷰·잠금 화면·금융 앱 하드 차단 |
| `TreeCompressorTest` | 17 | 자식 텍스트 접기, 편집칸·비밀번호·민감 뷰, 스크롤 안내, 120요소 컷, signature, 라벨 정리 |
| `AgentLoopTest` | 22 | 가짜 기기·가짜 모델로 전체 루프: 좌표 변환(양 제공자), 승인/거절/중지, 하드 차단, 화면 변화 시 건너뜀, 15스텝 제한, 모델 오류 |
| `VisionProfileTest` | 5 | 0~1000 정규화·이미지 픽셀→화면 픽셀 변환·클램프 |
| `PromptTest` | 4 | 시스템 프롬프트·턴 텍스트 구성 |
| `ConfirmQueueTest` | 7 | 승인·거절·취소·시간초과·스레드 대기 |
| `KeyVaultTest` | 9 | 가짜 AES-GCM으로 왕복·변조 감지·다른 키 실패·평문 미저장·마스킹 |
| `ModelClientTest` | 14 | 로컬 HTTP 스텁으로 Gemini/OpenAI 요청 헤더·경로·본문, 응답 파싱, 4xx 오류 문구, 연결 실패 |
| `UpdateInfoTest` | 10 | version.json 파싱·버전 비교·URL 검증·캐시버스터·오류 |
| `UpdateManifestTest` | 2 | 기본 업데이트 주소 · 커밋된 `updates/version.json`과 현재 빌드·APK 해시/크기 일치 |
| `UpdateDownloaderTest` | 16 | 200·리다이렉트·청크·최소 크기·APK 매직·덮어쓰기·실패 시 기존 파일 보존·https 필수 |
| `ApkProviderPathsTest` | 7 | authority·URI·경로 이탈·심볼릭 링크 방어 |
| `RedactorTest`, `RunFormatTest` | 10 | 로그 마스킹·서식 |

### 실기기에서 아직 검증하지 못한 것 (정직 메모)

이 작업 환경에는 안드로이드 기기·에뮬레이터가 없어 **APK 빌드·서명·정적 검증(aapt2 badging, lint)과 JVM 단위 테스트까지만** 확인했습니다. 아래는 실기기 첫 실행에서 확인이 필요합니다.

1. **접근성 서비스 연결·`takeScreenshot()` 실제 동작**: One UI/Android 14에서 캡처 결과·하드웨어 버퍼 변환, 333ms 간격 오류(코드 5) 재시도, `FLAG_SECURE` 오류 코드 6 동작.
2. **`TYPE_ACCESSIBILITY_OVERLAY` 창 표시**: 상태 알약·터치 마커·승인 카드가 다른 앱 위에 정상 표시되고 버튼이 눌리는지(제조사별 오버레이 정책 차이).
3. **`dispatchGesture` 탭·스와이프와 `ACTION_SET_TEXT` 입력**: 실제 앱(시계 알람, 유튜브 검색 등)에서 좌표·입력이 동작하는지, Compose 기반 앱에서 입력 필드 탐색이 되는지.
4. **실제 Gemini/OpenAI API 호출**: 단위 테스트는 로컬 스텁 서버로 요청 형식·파싱만 검증했습니다. 실제 키로 모델명(`gemini-2.5-flash`, `gpt-4o-mini`)이 호출되는지 **[키 검증]**으로 확인 필요. (2026-12 기준 모델명이며, 제공자 사정으로 바뀌면 모델명을 직접 입력)
5. **모델의 좌표 규칙 준수율**: Gemini 0~1000 정규화·OpenAI 이미지 픽셀 규칙을 프롬프트로 지시 — 실사용 정확도는 측정 전.
6. **음성 입력(RecognizerIntent ko-KR)** 과 [제한된 설정 허용] → 접근성 활성화 흐름.
7. **인앱 업데이트**: GitHub raw의 실제 version.json/APK 응답·해시는 확인했지만, 폰에서 [업데이트 확인] → 다운로드 → 설치 권한 → 시스템 설치 화면 → 덮어쓰기 설치는 실기기에서 확인이 남아 있습니다.
8. **성능·비용**: 스텝당 지연(캡처 0.3초 + 모델 1~3초 + 대기 0.5초)과 토큰 비용은 실기기·실키로 측정 필요.
9. 금융·인증 앱 **하드 차단 패키지 목록**은 공개된 대표 패키지명 예시이며, 국내 앱 버전에 따라 다를 수 있어 추가·수정이 필요할 수 있습니다.
