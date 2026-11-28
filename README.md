# 손 내밀기 PoC

React + Capacitor iPhone 앱에서 두 시험 계정을 연결한다. iPhone 홈·잠금 화면과 Apple Watch 스마트 스택의 WidgetKit 확장은 같은 Spring Boot 서버에 손을 내밀거나 잡는 명령을 보낸다.

## 빌드와 시험

Java 21과 Node 22를 사용한다. 서버 루트에서 `./gradlew clean test bootJar`를 실행한다. 앱은 `client`에서 `npm ci`, `npm run build`, `npx cap sync ios` 순서로 준비한다. `npm test`는 빌드된 서버 JAR와 Vite를 실행해 Chromium 세션 두 개로 초대 수락부터 응답 유실 재시도까지 재현한다. 처음에는 `npx playwright install chromium`이 필요하다.

iOS 프로젝트는 `client/ios/App/App.xcodeproj`에 있다. 생성 정의 변경 후 같은 폴더에서 `xcodegen generate`를 실행한다. App 스킴에서 Apple 개발 팀과 기기를 선택해 설치한다. 워치 앱·워치 위젯과 iPhone 위젯은 호스트에 포함된다. 기기 시험은 홈·잠금 화면 위젯 및 스마트 스택을 추가한 뒤 진행한다. 앱 안의 **기기 준비 상태**에는 페어링, 워치 앱 설치 여부, iPhone 위젯 수와 알림 권한이 표시된다.

## 시험 계정과 서버

Railway 서비스의 배포 루트는 `server`다. Dockerfile은 Boot JAR를 만들고 플랫폼의 PORT에 바인딩한다. `/health`로 상태를 확인한다. 별도의 무작위 `HANDON_TOKEN_A`와 `HANDON_TOKEN_B`를 서비스 변수로 설정한다. 앱에 HTTPS 서비스 주소와 해당 기기의 키를 입력한다. 디버그 빌드는 개발 도구가 주입한 HANDON_TRIAL_ORIGIN·HANDON_TRIAL_TOKEN으로도 기기 키체인을 초기화한다.

두 시험 계정은 단일 프로세스의 한 커플을 공유한다. **서비스가 재시작되면 초대·연결·손·입력 영수증·기기 등록이 초기화된다.** 시간 경계 실험은 테스트 전용 시계를 사용한다. 기본 동시 내밀기 실험은 최초 서버 접수 간격이 2초 이내면 병합한다. `HANDON_MERGE_SIMULTANEOUS=false`로 같은 입력을 명시적 잡기 후보와 비교할 수 있다.

APNs 발송에는 `APNS_TEAM_ID`, `APNS_KEY_ID`, `APNS_PRIVATE_KEY`가 필요하다. 기본 주제는 com.handon.poc이며 디버그 서명은 sandbox APNs를 사용한다. 등록 키와 기기 토큰은 공개 로그·저장소에 기록하지 않는다. 서버 로그는 논리 이벤트, 제공자 접수 상태, 원래 입력과 재생 결과를 구분한다. 수신 화면은 실제 기기에서 별도로 기록한다.

## 11월 28일 실측

| 시험 | 관측 |
| --- | --- |
| Spring Boot | 도메인·HTTP 시험 19건. 두 접수 순서의 1.999·2.000·2.001초, 24시간·6시간 정각, 재접수, 설정 네 조합, 지연 도착 정책 두 후보 확인 |
| 두 브라우저 | 실제 HTTP 응답만 끊은 후 같은 입력 키로 재시도해 양쪽에 맞잡은 손 표시 |
| iPhone 13 Pro | iOS 27.2.1. 서명·설치 후 시험 계정 A 화면 표시. B가 API에서 내민 손을 A가 앱에서 잡은 뒤 두 계정 모두 동일한 손과 리비전 2, 같은 유지 기한을 반환 |
| 워치·위젯 준비 | iPhone은 워치 페어링을 확인했다. 설치 버튼 조작 후에도 워치 앱 미설치였다. iPhone 위젯은 최초 0개에서 3개로 바뀌었고 알림은 미요청이었다. watchOS 전용 스킴은 서명 빌드에 성공했다. |
| 남은 기기 실험 | 두 iPhone 위젯의 첫 갱신, 잠금 화면 인증 취소·앱 전환 수, 워치 스택·알림 액션, APNs 접수 및 실제 표시, 독립 재현 |

실기기 UI 시험의 DeviceSmoke는 시험 계정 A를 준비한 iPhone에서 실행한다. PeerRun에는 B가 보낸 유효한 손이 필요하다. 테스트는 실제 손을 잡고 전후 화면을 Xcode 결과 번들에 첨부한다.
