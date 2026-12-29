<div align="center">

<img src="docs/icon.svg" width="96" height="96" alt="Otolune 아이콘" />

# Otolune

**일본어 제목의 발음을 한글이나 로마자로 보여 주는 안드로이드용 Spotify 플레이어**

`夜に駆ける`가 앱과 홈 화면 위젯, 알림창에 `夜に駆ける (요루니 카케루)` 또는 `夜に駆ける (Yoru ni Kakeru)`로 표시됩니다.

[![CI](https://github.com/banb3515/otolune/actions/workflows/ci.yml/badge.svg)](https://github.com/banb3515/otolune/actions/workflows/ci.yml)
[![최신 릴리스](https://img.shields.io/github/v/release/banb3515/otolune?label=release)](https://github.com/banb3515/otolune/releases)
[![라이선스: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)
[![플랫폼](https://img.shields.io/badge/platform-Android%2012%2B-lightgrey)](#필요한-것)

[English](README.md) · **한국어**

[기능](#기능) · [설치](#설치) · [빌드](#빌드) · [동작 방식](#동작-방식) · [자주 묻는 질문](#자주-묻는-질문) · [개발](#개발)

<img src="docs/screenshots/ko/unfolded.png" width="820" alt="폴더블을 펼친 화면. 메뉴와 플레이리스트, 곡 목록, 재생 화면이 나란히 있다" />

<img src="docs/screenshots/ko/home.png" width="270" alt="바로가기와 최근 재생한 곡, 떠 있는 재생 막대가 있는 홈 화면" /> <img src="docs/screenshots/ko/player.png" width="270" alt="제목 아래에 발음이 나오는 재생 화면" /> <img src="docs/screenshots/ko/library.png" width="270" alt="보관함" />

</div>

> [!IMPORTANT]
> - Otolune은 **비공식** 프로젝트이며, Spotify와 제휴하거나 후원받지 않습니다.
> - 음악을 직접 재생하지 않습니다. 휴대폰의 Spotify 앱이나 다른 Spotify Connect 기기를 조작하며, 이때 **Spotify Premium**이 필요합니다.
> - APK에는 Spotify Client ID가 들어 있지 않습니다. **각자 무료로 만들어** 앱에 입력해야 합니다.

## 기능

- **한글·로마자 발음.** 일본어 제목의 발음을 기기에서 바로 생성합니다. 표시 여부를 설정할 수 있고, 틀린 발음은 직접 수정하고 파일로 백업할 수 있습니다. 아티스트와 앨범 이름에도 발음이 나옵니다.
- **발음으로 찾기.** `텐고쿠`나 `tengoku`를 입력하면 좋아요 표시한 곡과 내 플레이리스트에서 `天国`를 찾습니다. 최근 검색어는 휴대폰에만 저장되고, 지울 수 있습니다.
- **한국어와 영어.** 휴대폰 언어를 따르며, Android 13 이상에서는 설정에서 직접 고를 수 있습니다.
- **내 Spotify.** 플레이리스트, 좋아요 표시한 곡, 검색, 최근·자주 듣는 곡, 다음 곡, 재생 기기 선택.
- **폴더블 화면.** 펼치면 플레이리스트, 곡 목록, 재생 화면이 나란히 나옵니다.
- **곡 메뉴.** 곡을 길게 눌러 재생목록이나 플레이리스트에 추가하고, 앨범·아티스트를 열고, 공유하거나 제목과 발음을 복사합니다. 곡을 오른쪽으로 밀어도 재생목록에 추가됩니다.
- **플레이리스트 편집.** 새로 만들고, 곡을 추가·삭제하고, 끌어서 순서를 바꿉니다.
- **보관함.** 목록이나 격자로 보고, 다섯 가지 방식으로 정렬합니다. 길게 누른 채 끌어서 순서를 직접 지정할 수 있습니다.
- **밀어서 넘기기.** 떠 있는 재생 막대를 왼쪽으로 밀면 다음 곡, 오른쪽으로 밀면 이전 곡입니다.
- **홈 화면 위젯.** 크기를 바꾸면 레이아웃이 따라 바뀌고, 시간 막대와 셔플·반복 버튼이 있습니다. 가장 큰 크기에는 다음 곡 목록이 나오고, 누르면 바로 재생됩니다.
- **알림창 플레이어.** 제목 옆에 발음이 표시되고, Spotify가 종료돼도 일시 정지 상태로 남습니다. 거기서 재생을 누르면 Spotify를 깨워 이어서 재생합니다. 설정에서 Spotify의 플레이어를 숨기고, Otolune을 배터리 절전에서 제외할 수 있습니다.
- **휴대폰에서 재생.** 곡을 고르면 Spotify가 꺼져 있어도 휴대폰에서 재생합니다. 다른 기기에서 이미 듣고 있으면 그 기기에서 재생합니다.
- **두 번 탭해서 좋아요.** 재생 화면의 앨범 커버를 두 번 탭하면 좋아요가 표시되고, 좌우로 밀면 이전 곡·다음 곡으로 넘어갑니다.
- **노래방 번호.** 재생 화면과 곡 메뉴에 TJ와 KY(금영) 번호를 표시합니다. 처음에는 꺼져 있으며 설정에서 켤 수 있습니다.
- **담긴 플레이리스트.** 곡 메뉴에서 이 곡이 어느 플레이리스트에 있는지 보여 주고, 이미 있는 곳에 추가하려 하면 먼저 묻습니다.
- **중복 곡 정리.** 플레이리스트 편집 화면에서 여러 번 담긴 곡을 찾아, 고른 것만 하나씩 남깁니다.
- **여러 곡 선택.** 여러 곡을 골라 한 번에 플레이리스트에 추가하거나 옮기고 뺍니다.
- **신곡 알림.** 고른 아티스트의 새 앨범이나 싱글이 나오면 알려 줍니다. 하루에 한 번 확인합니다.
- **말로 곡 찾기.** 일본어나 한국어로 제목을 말하면 찾아 줍니다. 보관함에 있는 곡이면 바로 재생합니다.
- **이어 듣기.** 플레이리스트와 앨범마다 마지막으로 듣던 곡과 위치를 기억합니다.
- **단어별 읽기.** 재생 화면에서 제목을 누르면 단어마다 어떻게 읽는지 보여 줍니다.
- **탁상 모드.** 폴더블을 반쯤 접어 세우면 탁상용 화면이 나옵니다. 안쪽 화면은 위에 커버, 아래에 조작 버튼을 두고 바깥 화면은 둘을 나란히 둡니다. 충전하면서 가로로 두어도 나옵니다.
- **재생 타이머.** 5분부터 2시간, 또는 직접 설정한 시간이 지나거나 지금 곡이 끝나면 음악이 자동으로 멈춥니다. 소리가 서서히 작아지게 할 수도 있습니다.
- **다른 기기 음량.** 음량 조절을 지원하는 PC나 스피커라면 기기 목록에서 음량을 바꿀 수 있습니다.
- **빠른 실행.** 빠른 설정 타일로 재생하거나 멈추고, 앱 아이콘을 길게 눌러 좋아요 표시한 곡을 바로 재생합니다.
- **새 버전 알림.** GitHub에 새 릴리스가 올라오면 알려 줍니다.
- **유리와 그라데이션.** 화면 색이 지금 곡의 앨범 커버를 따라갑니다.

<div align="center">

<img src="docs/screenshots/ko/widget.png" width="420" alt="발음과 시간 막대, 조작 버튼이 있는 홈 화면 위젯" />

</div>

## 필요한 것

- Android 12 이상
- Spotify 앱과 Spotify Premium
- 본인의 Spotify Client ID(무료)
- 빌드할 때: Android SDK, JDK 17 이상

## 설치

1. [Releases](https://github.com/banb3515/otolune/releases)에서 APK를 내려받아 설치합니다.
2. [Spotify 개발자 대시보드](https://developer.spotify.com/dashboard)에서 앱을 만들고 **Web API**와 **Android**를 켭니다. 아래 값은 Otolune 첫 화면에서도 복사할 수 있습니다.
   - Redirect URI: `otolune://callback`
   - Android 패키지: `app.otolune`
   - SHA-1: `24:0D:80:D0:30:C2:10:8A:F7:5D:FB:CD:9E:B1:83:43:29:9A:EE:E8`
3. 만든 앱의 Client ID를 Otolune에 붙여 넣고, Spotify를 연결한 뒤 **알림 접근**을 허용합니다.

## 빌드

1. 위와 같이 Spotify 앱을 만들되, SHA-1은 본인 서명 키의 값(`./gradlew signingReport`)을 등록합니다.
2. `local.properties`에 Client ID를 입력하면 앱에 포함됩니다. 입력하지 않으면 앱에서 물어봅니다.

   ```properties
   spotify.clientId=YOUR_CLIENT_ID
   ```

3. 빌드해서 설치합니다. 이 빌드는 내 컴퓨터의 디버그 키로 서명되며, 본인 휴대폰에서 쓰는 용도입니다.

   ```sh
   ./gradlew :app:assembleRelease
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```

다른 사람에게 나눠 줄 때는 `./gradlew :app:assembleDist`를 사용합니다. Client ID가 포함되지 않고 본인 키로 서명됩니다. `storeFile`, `storePassword`, `keyAlias`를 적은 파일의 경로를 `local.properties`의 `signing.properties`에 적어 주세요. 이 파일은 저장소에 올리지 마세요. 서명 키가 다른 APK는 덮어쓸 수 없으니, 기존 앱을 먼저 삭제해야 합니다.

## 동작 방식

- **발음.** [Kuromoji](https://github.com/atilika/kuromoji)와 IPADIC 사전으로 제목을 가나로 바꾸고, 그 가나를 한글이나 로마자(헵번식)로 옮깁니다. 알려진 예외는 [`overrides.tsv`](app/src/main/resources/reading/overrides.tsv)에 있습니다.
- **재생.** 휴대폰에서 바뀐 내용은 Spotify의 미디어 세션에서 바로 받습니다. 좋아요, 다음 곡, 다른 기기 같은 나머지는 Web API로 채웁니다.
- **로그인.** PKCE 방식이라 비밀키가 없습니다. 토큰은 기기 안에 암호화해 보관하고, Otolune이 따로 운영하는 서버는 없습니다.
- **노래방 번호.** 켜면 곡 제목을 비공식 서비스인 [api.manana.kr](https://api.manana.kr/karaoke)로 보내고, 거기에 TJ 번호가 없으면 TJ미디어 홈페이지에서도 찾습니다. 찾은 번호는 폰에 저장합니다. Otolune은 TJ미디어·금영과 관련이 없습니다.
- **업데이트.** 하루에 한 번 GitHub에서 최신 릴리스를 확인합니다. 사용자 정보는 보내지 않으며, 저절로 설치하지도 않습니다.

## 자주 묻는 질문

**왜 Client ID를 직접 만들어야 하나요?**
Spotify는 개인 개발자 앱을 쓸 수 있는 사용자를 몇 명으로 제한합니다. 그래서 하나의 Client ID를 모두가 함께 쓸 수 없습니다.

**알림 접근은 왜 필요한가요?**
Android에서 다른 앱의 재생 상태를 읽고 조작하려면 이 권한이 있어야 합니다. Otolune은 Spotify에만 사용합니다.

**발음이 틀렸어요.**
노래 제목은 특이하게 읽는 경우가 많습니다. 곡을 길게 누르거나 재생 화면의 ⋮를 누른 뒤 **발음 수정**을 선택해 주세요.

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

[MIT](LICENSE). 함께 쓰인 라이브러리와 사전의 라이선스는 [THIRD_PARTY_LICENSES.txt](THIRD_PARTY_LICENSES.txt)에 있습니다.
