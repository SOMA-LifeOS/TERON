# TERON SOMA 계정

## 운영 연결

첫 화면에서 SOMA 계정으로 로그인하거나 **아이디 없이 사용**으로 기기 기록을 연다. 나중에 로그인하려면 **설정 → SOMA 로그인**을 누른다. 로그인한 뒤에는 같은 위치에 **SOMA 계정 관리**가 표시된다. 여기서 이메일 인증과 로그아웃을 관리한다.

COTEK과 같은 아이디 또는 인증된 이메일로 로그인한다. 앱은 `soma-teron`에서 별도의 세션을 받아 프로세스 메모리에서만 사용한다. 앱을 종료하면 다시 로그인한다. 모든 기기 로그아웃은 같은 SOMA 계정의 다른 앱에도 적용된다. 운동 기록의 소유자와 기존 동기화 설정은 유지한다.

## 계정에 저장한 자료 보기

| 위치 | 확인할 수 있는 내용 |
| --- | --- |
| 설정 → SOMA 계정 관리 → SOMA 기록 보기 | 운동·식사·체중의 날짜와 요약 |
| 설정 → SOMA 계정 관리 → 보관함 | 식품·루틴·식사 구성의 이름, 설명이 있는 경우 세부 내용, 수정일 |

보관함에서 종류를 선택해 **이전**과 **다음**으로 10개씩 본다. 목록을 열 때만 조회하며 **닫기**를 누르면 목록을 비운다. 연결이 끊기면 **다시 시도**를 누른다. 로그인이 만료된 경우 목록을 닫고 **이 기기에서 로그아웃**을 누른 뒤 다시 로그인한다.

두 화면 모두 읽기 전용이다. 기존 기기 기록이나 식품·운동 루틴·식사 구성에 항목을 추가하거나 덮어쓰지 않는다. Android에서 기기 기록을 계정에 올리는 동작은 **기기 기록 올리기**에서 별도로 선택하고 동의해야 한다.

### 개발 및 검증 범위

Android와 iOS는 같은 Compose 화면을 사용하며 로그인 세션은 기기마다 별도다. 보관함은 `POST /functions/v1/soma-teron/v1/library/list`에 설치 식별자와 종류(`food`·`routine`·`template`), 조회 한도, 필요한 경우 다음 페이지의 기준값을 보낸다. 계정이 바뀌거나 세션이 만료되면 이전 응답을 버린다. 공통 테스트는 합성 계정, 잘못된 목록, 페이지 중복, 로그아웃과 재시도를 확인한다. 기기 화면과 배포된 서비스의 결과는 별도로 검증한다.

Android 빌드는 공개 프로젝트 설정을 기본으로 사용하고 `TERON_SOMA_PROJECT_REF`로 변경할 수 있다. iOS는 같은 이름의 Xcode 빌드 설정을 사용한다. 아래는 별도의 로컬 개발 환경과 이전 검증 이력이다.

## 로컬 개발 환경

TERON의 **설정 → 계정 및 앱 정보 → SOMA 계정 (개발 환경)**에서 SOMA 통합 계정을 만들고 로그인한다. 이 기능은 SOMA Foundation의 Identity API(`openapi.json` 1.0.0)를 그대로 쓴다. 실제 SSO(앱 간 세션 공유)는 범위 밖이다. LATO와 같은 이메일·비밀번호로 각 앱에서 따로 로그인하고, 두 앱은 같은 `soma_user_id`를 받는다.

SOMA 세션은 기존 Personal OS/Supabase 로그인과 완전히 분리돼 있다. SOMA 로그인은 `claimLocalRows`를 호출하지 않으며 Room DB, 운동 기록, 기존 로그인 설정을 읽거나 바꾸지 않는다.

## 빌드별 노출

| 빌드 | `SOMA_IDENTITY_ENV` | `SOMA_DEV_PRODUCT_PROOF` | 설정 메뉴 |
|---|---|---|---|
| debug | `local-dev` | true | 보임 |
| qa | `""` | false | 없음 |
| release | `""` | false | 없음 |

위 표는 로컬 개발 메뉴에만 적용된다. `SomaEnvironment.fromBuild`는 `local-dev`만 `http://127.0.0.1:58421`로 바꾼다. Android debug에서 이 메뉴를 쓰려면 `-PteronLocalDevelopment=true`를 지정한다. QA 빌드는 개발 메뉴를 숨기고 SOMA 계정 화면을 사용한다.

- Foundation의 합성 이메일 제한(`@example.test`)과 로컬 자동 이메일 확인을 그대로 따르고 화면에도 그렇게 표시한다.
- 평문 HTTP는 debug 소스셋의 `app/src/debug/res/xml/soma_dev_network_security.xml`에서 `127.0.0.1`·`localhost`만 허용한다. main 매니페스트의 `usesCleartextTraffic=false`는 그대로다. `AndroidSomaTransport`도 http는 루프백만, 그 밖은 https만 받으며 프록시·리디렉션·캐시를 쓰지 않고 응답을 64KB로 제한한다.

## 실행

```powershell
./gradlew -PteronLocalDevelopment=true -PfitnessDeviceChecks=true :app:assembleDebug
```

`fitnessDeviceChecks=true`이면 `com.yeonsik.fitnessapp.devicechecks`로 설치돼 기존 설치와 데이터를 공유하지 않는다. Foundation은 Host를 `127.0.0.1`·`localhost`·`api`만 허용하므로 에뮬레이터의 `10.0.2.2`는 거부된다. 에뮬레이터와 USB 실기기 모두 포트를 역방향 연결한다.

```powershell
adb reverse tcp:58421 tcp:58421
```

iOS에서는 SwiftUI 호스트에 공통 Compose 계정 화면을 연결한다. 개발용 세션은 기존 로컬 Keychain을 사용한다.

## 화면과 동작

- **로그인 / 계정 만들기**: 이메일, 비밀번호(12자 이상, UTF-8 72바이트 이하), 비밀번호 확인, 표시 이름(1–40자)을 앱에서 먼저 검증한다. 가입하면 Foundation이 SOMA UUID를 만든다. 같은 계정으로 로그인하면 같은 UUID를 받는다.
- **계정**: 표시 이름, 이메일(이 기기에서 입력한 값), 선택해 복사할 수 있는 SOMA 계정 ID, 서버 확인 여부를 표시한다.
- **TERON 제품 연결 (개발 전용)**: Foundation의 개발용 `POST /dev/teron/proofs`로 합성 TERON 발급자의 테스트 계정을 확인한 뒤 `PUT /v1/me/products/teron`으로 연결한다. 증명은 현재 세션에 묶이고 60초 뒤 만료된다. 이 경로는 실제 TERON 로그인이나 Personal OS 계정의 소유 증명이 아니며 `SOMA_DEV_PRODUCT_PROOF`가 true인 debug 빌드에서만 열린다. 실제 제품 계정 소유 증명은 구현하지 않았다.
- **기록 동기화**: 항상 "꺼짐"이다. 계정 연결과 기록 동기화는 별개의 상태로 표시하며, 동기화는 별도 동의 기능이 생기기 전까지 제공하지 않는다.
- **다른 계정으로 전환**: `previous_refresh_token`과 함께 로그인한다. 성공하면 이전 계정의 TERON 세션만 끝난다. 비밀번호가 틀리면 현재 계정을 유지한다.
- **로그아웃**: 확인 후 로컬 세션을 먼저 지우고 서버 세션을 폐기한다. access 토큰이 만료됐으면 refresh 토큰으로 `/v1/sessions/end`를 호출한다. 서버에 닿지 못하면 서버 세션이 만료 시각까지 남을 수 있다고 알린다. LATO 등 다른 앱의 로그인은 그대로다.
- **복원**: 앱을 다시 열면 저장된 사본을 "미확인"으로 먼저 보여 주고 `/v1/me`로 확인한다. access가 만료됐으면 refresh 후 확인하고, refresh도 거부되면 세션 만료로 저장소를 지운다. 오프라인이면 미확인 상태와 다시 시도 버튼을 표시한다.

오류는 인증 실패, 중복 가입, 네트워크, 서버 장애(5xx), 요청 제한(429), 세션 만료, 소유 증명 실패, 연결 충돌로 나눠 표시한다. 비밀번호는 `rememberSaveable`에 넣지 않고 제출 후 지운다.

## 세션과 사용자 분리

- 토큰은 AndroidKeyStore AES-256-GCM 키(`teron:soma-session:v1`)로 암호화해 `teron_soma_session_v1` 설정 파일에 한 레코드로 저장한다. 저장에 실패하면 새로 연 서버 세션을 폐기한다. 로그와 다른 설정 파일에는 토큰을 쓰지 않으며 `SomaStoredSession.toString()`은 값을 가린다.
- `allowBackup=false`이고 데이터 추출 규칙이 shared_prefs 전체를 백업·기기 이전에서 제외한다.
- 전환·로그아웃·복원은 한 번에 하나씩 실행한다. 세대 번호로 이전 계정에 대한 늦은 응답을 버린다. refresh로 토큰이 바뀌면 새 쌍을 저장한 뒤에만 쓴다.
- SOMA 계정 데이터는 내려받거나 캐시하지 않는다. 전환하면 이전 계정의 이름·이메일·UUID·연결된 제품 UID가 화면에 남지 않는다.
- TERON 운동·식단·체중 기록은 계정과 무관한 기기 데이터다. 로그인·전환·로그아웃해도 병합·이전·삭제하지 않는다.

## 코드

- `shared/src/commonMain/.../core/somaaccount/`: 모델, 입력 검증과 문구, `SomaIdentityApi`, `SomaAccountController`
- `shared/src/commonTest/.../core/somaaccount/`: 계약 페이크 `FakeFoundation`, 컨트롤러 테스트
- `app/src/main/kotlin/.../feature/somaaccount/`: `AndroidSomaTransport`, `AndroidSomaSessionVault`, ViewModel, Compose 화면
- 기존 파일 변경: `app/build.gradle`의 BuildConfig 두 값, 매니페스트의 Activity 등록과 debug 네트워크 보안 설정, `SettingsScreen.kt`의 메뉴 한 줄

Room 스키마(v62), 기존 기록, 기존 로그인은 바꾸지 않았다.

## 검증 기록 (2026-12-20)

| 항목 | 방법 | 결과 |
|---|---|---|
| 컨트롤러 | `SomaAccountControllerTest` 20개 (계약 페이크) | 통과 |
| 빌드 정책 | `SomaAccountBuildPolicyTest` 2개 | 통과 |
| 회귀 | `:shared:testAndroidHostTest :app:testDebugUnitTest assembleDebug` | 806개 중 실패 0, 건너뜀 2 |
| 컴파일 | `compileDebugKotlin`, `compileReleaseKotlin` | 성공 |
| Android 기기 | 에뮬레이터 Android 17 (x86_64), Foundation 계약 스텁 | 아래 표 |

Docker와 WSL이 없는 PC여서 실제 Foundation(PostgreSQL·Supabase Auth)은 띄우지 못했다. 기기 테스트는 OpenAPI 계약(Host 검사, 토큰 회전, 이전 세션 폐기, 개발용 TERON 증명, 401/403/409/422 응답)을 흉내 낸 로컬 스텁으로 했다. 실제 Foundation 대상 E2E는 아직 하지 않았다.

| 기기 시나리오 (스텁) | 결과 |
|---|---|
| 가입 입력 검증 | 서버 요청 없이 오류 표시 |
| A 가입 | UUID 발급, 서버 확인됨 |
| 개발용 TERON 연결: 틀린 비밀번호 / 맞는 비밀번호 | 소유 증명 실패 표시 / 연결됨, 동기화 꺼짐 |
| 보안 저장소 파일 | 암호문만 있음, 기존 Supabase 설정에 SOMA 흔적 없음 |
| 강제 종료 후 재실행(access 만료) | refresh→`/me`로 복원, 연결 유지 |
| LATO에서 같은 A로 로그인 | 같은 UUID |
| LATO에서 전환·로그아웃 뒤 TERON | A로 로그인 유지 |
| B로 전환, 틀린 비밀번호 | A 유지 |
| B로 전환 | B 정보만 표시, A의 TERON 세션 폐기 |
| 오프라인 새로고침 → 재연결 후 다시 시도 | 미확인+네트워크 오류 → 확인됨 |
| 로그아웃 | 서버 세션 0개, 저장소 파일 비어 있음 |
| logcat | 토큰 없음 |

refresh까지 만료된 경우, 서버 5xx, 연결 충돌, 저장소 저장 실패는 단위 테스트로만 검증했다.

## 남은 일

- 실제 Foundation으로 위 기기 시나리오를 다시 실행한다.
- 실제 TERON 제품 계정 소유 증명을 설계·구현한다. 그 전까지 제품 연결은 개발 전용이다.
- 상태 머신과 API 계약은 `:shared`에 한 번 구현했지만 Compose 화면은 Android `app` 모듈에 있다. [공통 개발 기준](architecture/ANDROID_IOS_DEVELOPMENT.md)에 맞추려면 화면을 `:shared`의 공통 UI로 옮기고, iOS 호스트에 Keychain 저장소와 전송 계층을 연결해 같은 시나리오를 검증한다.
- 운영 환경(TLS, 실제 이메일 확인, 비밀번호 재설정)이 준비되면 운영 주소를 별도 환경으로 추가한다.
- 기록 동기화는 별도 동의 설계와 함께 구현한다.
