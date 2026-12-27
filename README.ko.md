<div align="center">

<img src="docs/icon.svg" width="96" height="96" alt="Otolune 아이콘" />

# Otolune

**일본어 제목을 한글로 읽어 주는 안드로이드용 Spotify 플레이어**

`夜に駆ける`가 앱과 홈 화면 위젯, 알림창에 `夜に駆ける (요루니 카케루)`로 표시됩니다.

[![라이선스: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)
[![플랫폼](https://img.shields.io/badge/platform-Android%2012%2B-lightgrey)](#필요한-것)

[English](README.md) · **한국어**

[기능](#기능) · [빌드와 설치](#빌드와-설치) · [동작 방식](#동작-방식) · [자주 묻는 질문](#자주-묻는-질문) · [개발](#개발)

<img src="docs/screenshots/home.png" width="270" alt="바로가기와 최근 재생한 곡, 떠 있는 재생 막대가 있는 홈 화면" /> <img src="docs/screenshots/player.png" width="270" alt="제목 아래에 발음이 나오는 재생 화면" /> <img src="docs/screenshots/library.png" width="270" alt="격자형 보관함" />

</div>

> [!IMPORTANT]
> - Otolune은 **비공식** 프로젝트이며, Spotify와 제휴하거나 후원받지 않습니다.
> - 음악을 직접 재생하지 않습니다. 휴대폰의 Spotify 앱이나 다른 Spotify Connect 기기를 조작하며, 이때 **Spotify Premium**이 필요합니다.
> - APK는 제공하지 않습니다. 본인의 Spotify Client ID로 직접 빌드해 주세요.

## 기능

- **한글 발음.** 일본어 제목의 발음을 기기에서 바로 생성합니다. 표시 여부를 설정할 수 있고, 틀린 발음은 직접 수정할 수 있습니다.
- **내 Spotify.** 플레이리스트, 좋아요 표시한 곡, 검색, 최근·자주 듣는 곡, 다음 곡, 재생 기기 선택.
- **보관함.** 목록이나 격자로 보고, 다섯 가지 방식으로 정렬합니다. 길게 누른 채 끌어서 순서를 직접 지정할 수 있습니다.
- **밀어서 넘기기.** 떠 있는 재생 막대를 왼쪽으로 밀면 다음 곡, 오른쪽으로 밀면 이전 곡입니다.
- **홈 화면 위젯.** 크기를 바꾸면 레이아웃이 따라 바뀌고, 시간 막대와 셔플·반복 버튼이 있습니다. 가장 큰 크기에는 다음 곡 목록이 나오고, 누르면 바로 재생됩니다.
- **알림창 플레이어.** 제목 옆에 발음이 표시되고, Spotify가 종료돼도 일시 정지 상태로 남습니다. 거기서 재생을 누르면 Spotify를 깨워 이어서 재생합니다.
- **두 번 탭해서 좋아요.** 재생 화면의 앨범 커버를 두 번 탭하면 좋아요가 표시되고, 좌우로 밀면 이전 곡·다음 곡으로 넘어갑니다.
- **재생 타이머.** 5분부터 2시간, 또는 직접 설정한 시간이 지나면 음악이 자동으로 멈춥니다.
- **유리와 그라데이션.** 화면 색이 지금 곡의 앨범 커버를 따라갑니다.

<div align="center">

<img src="docs/screenshots/widgets.png" width="360" alt="두 가지 크기의 홈 화면 위젯" />

</div>

스크린샷은 모의 서버의 예시 데이터와 임시 커버로 촬영했습니다.

## 필요한 것

- Android 12 이상
- Spotify 앱과 Spotify Premium
- Spotify Client ID(무료)
- 빌드할 때: Android SDK, JDK 17 이상

## 빌드와 설치

1. [Spotify 개발자 대시보드](https://developer.spotify.com/dashboard)에서 앱을 만들고 **Web API**와 **Android**를 켭니다.
   - Redirect URI: `otolune://callback`
   - Android 패키지: `app.otolune`과 서명 키의 SHA-1(`./gradlew signingReport`)
2. `local.properties`에 Client ID를 입력합니다. 비워 두고 앱에서 입력해도 됩니다.

   ```properties
   spotify.clientId=YOUR_CLIENT_ID
   ```

3. 빌드해서 설치합니다. 릴리스 빌드는 내 컴퓨터의 디버그 키로 서명되므로, 배포하려면 따로 만든 키를 쓰세요.

   ```sh
   ./gradlew :app:assembleRelease
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```

4. 앱을 열어 Spotify를 연결하고 **알림 접근**을 허용합니다.

## 동작 방식

- **발음.** [Kuromoji](https://github.com/atilika/kuromoji)와 IPADIC 사전으로 제목을 가나로 바꾸고, 그 가나를 한글로 옮깁니다. 알려진 예외는 [`overrides.tsv`](app/src/main/resources/reading/overrides.tsv)에 있습니다.
- **재생.** 휴대폰에서 바뀐 내용은 Spotify의 미디어 세션에서 바로 받습니다. 좋아요, 다음 곡, 다른 기기 같은 나머지는 Web API로 채웁니다.
- **로그인.** PKCE 방식이라 비밀키가 없습니다. 토큰은 기기 안에 암호화해 보관하고, Otolune이 따로 운영하는 서버는 없습니다.

## 자주 묻는 질문

**알림 접근은 왜 필요한가요?**
Android에서 다른 앱의 재생 상태를 읽고 조작하려면 이 권한이 있어야 합니다. Otolune은 Spotify에만 사용합니다.

**발음이 틀렸어요.**
노래 제목은 특이하게 읽는 경우가 많습니다. 곡을 길게 누르거나 재생 화면의 연필을 눌러 수정해 주세요.

**Spotify 앱 안에 발음을 띄울 수는 없나요?**
없습니다. Android에서는 한 앱이 다른 앱의 화면을 바꿀 수 없어서, 별도의 플레이어로 만들었습니다.

## 개발

디버그 빌드는 내 컴퓨터의 모의 서버에 연결하므로 Spotify 계정 없이 써 볼 수 있습니다.

```sh
node tools/mock-spotify.mjs
adb reverse tcp:8787 tcp:8787
./gradlew :app:installDebug
```

테스트: `./gradlew :app:testDebugUnitTest`

## 라이선스

[MIT](LICENSE)
