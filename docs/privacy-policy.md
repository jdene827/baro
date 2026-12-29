# 바로 (Baro · app.baro) 개인정보처리방침

시행일: 2026년 12월 29일 (버전 1.2.23)
공개 URL: https://jdene827g.github.io/baro/privacy.html

## 1. 수집하거나 전송되는 정보

앱은 계정 가입 없이 사용하며, 이름·연락처·위치 정보를 수집하지 않습니다. 다만 앱에 포함된 Google 광고·사용 통계 SDK를 통해 아래 정보가 Google로 전송될 수 있습니다.

- **광고(Google AdMob, play-services-ads 25.5.0)**: 광고 ID, IP 주소, 기기·앱 정보, 광고 상호작용 정보
- **사용 통계(Firebase Analytics)**: 앱 인스턴스 ID, 기기·앱 정보(기기 모델, OS 버전, 앱 버전 등), 비식별 기능 사용 이벤트(이벤트 이름과 사용 횟수 — 앱 실행, 후레시 토글, 카운터·스탑워치 사용, 볼륨 조절, 투명도·아이콘 크기 변경, 위치 잠금·그룹 설정·아이콘 정렬 등)

이 정보는 광고 게재, 앱 사용 통계·기능 개선 목적으로 사용됩니다. 버튼 설정·그룹·위치·카운터 값·언어·제어 센터 순서 등 앱 기능 데이터는 기기 안에만 저장되며 개발자 서버로 전송되지 않습니다. Firebase Analytics로는 **이벤트 이름만 전송**하며, 카운터 값, 볼륨·투명도·아이콘 크기 수치, 버튼 인덱스, 그룹 ID, 설정 목록 등 상세 값이나 식별성 파라미터는 전송하지 않습니다. 앱 실행 통계에는 **사용자가 실행한 앱의 패키지명이나 설치 앱 목록을 포함하지 않습니다**.

## 2. 앱 권한과 사용 목적

- **다른 앱 위에 표시(`SYSTEM_ALERT_WINDOW`)**: 다른 앱을 쓰는 동안 화면 위에 플로팅 버튼과 제어 팝업을 표시
- **시스템 설정 변경(`WRITE_SETTINGS`)**: 제어 센터에서 화면 밝기·자동 밝기 조절
- **알림(`POST_NOTIFICATIONS`, Android 13+)**: 포그라운드 서비스 실행 상태 알림 표시 (거부해도 오버레이는 동작)
- **Wi-Fi·네트워크 상태(`ACCESS_WIFI_STATE`, `ACCESS_NETWORK_STATE`)**: 제어 센터의 Wi-Fi·모바일 데이터 상태 표시
- **블루투스(`BLUETOOTH`, `BLUETOOTH_ADMIN`, `BLUETOOTH_CONNECT`)**: 블루투스 상태 표시, Android 12 이하에서 켜기/끄기 전환 (Android 13+는 설정 화면 열기). `BLUETOOTH_ADMIN`은 Android 11 이하에서 블루투스 상태 확인·제어에만 사용합니다.
- **설치된 앱 조회**: 버튼에 넣을 앱을 고르기 위해 실행 가능한 앱 목록·이름을 기기 안에서만 읽음 (저장·전송 안 함)
- **후레시**: `CameraManager.setTorchMode`만 사용. `CAMERA` 권한·사진·동영상 접근 없음

앱은 접근성 서비스를 사용하지 않으며 다른 앱의 화면 내용을 읽지 않습니다. `ACCESS_LOCATION_EXTRA_COMMANDS` 권한도 사용하지 않습니다.

## 3. 광고

홈 화면 하단 배너, 버튼 추가 시 보상형 광고, 종료 확인 팝업 배너에 Google AdMob을 사용합니다. Google의 처리 방식은 [Google 파트너 사이트 정책](https://policies.google.com/technologies/partner-sites)을 따릅니다. 기기 설정에서 광고 ID를 재설정하거나 맞춤 광고를 끌 수 있습니다.

**유럽 경제 지역(EEA)·영국·스위스 광고 동의**: 위 지역에서는 앱을 처음 실행할 때 Google UMP(User Messaging Platform) 동의 양식으로 광고 개인정보 처리(맞춤 광고 등)에 대한 동의 여부를 묻습니다. 동의하지 않아도 앱의 모든 기능은 그대로 사용할 수 있으며, 이 경우 맞춤 광고가 아닌 광고만 게재되거나 광고가 표시되지 않을 수 있습니다. 동의는 언제든 앱 설정의 **「개인정보 보호 설정」**(광고 개인정보 설정, 영어 화면 `Privacy options`) 항목에서 변경하거나 철회할 수 있습니다.

## 4. 사용 통계 (Firebase Analytics)

기능 사용 통계를 위해 Google Firebase Analytics를 사용합니다. 앱 인스턴스 ID·기기 및 앱 정보와 함께 **기능별 익명 사용 이벤트(이벤트 이름과 사용 횟수)만** 전송하며, 카운터 값, 볼륨·투명도·아이콘 크기 수치, 버튼 인덱스, 그룹 ID, 설정값 등 상세 정보는 전송하지 않습니다. [Firebase 개인정보 보호 안내](https://firebase.google.com/support/privacy), [Google 개인정보처리방침](https://policies.google.com/privacy)을 따릅니다.

## 5. 보관 및 삭제

사용자 데이터는 기기 안에만 저장되며 개발자 서버에는 저장하지 않습니다. 내보내기 파일은 사용자가 고른 위치에만 저장됩니다. Android 기기 백업 설정에 따라 일부 설정이 사용자의 Google 계정 백업에 포함될 수 있으며 보상 관련 정보(`reward_entitlement_prefs.xml`)는 백업에서 제외되어 있습니다. 앱을 삭제하면 기기 안 데이터가 함께 삭제됩니다. Google에 전송된 정보는 Google의 보관·삭제 정책을 따릅니다.

## 6. 아동

만 13세 미만 아동을 대상으로 하지 않습니다.

## 7. 문의

jdene827@gmail.com

---

# Baro (app.baro) Privacy Policy

Effective date: December 29, 2026 (version 1.2.23)

The English version of this policy is included in `docs/privacy-policy.html` (`#en` section) and at https://jdene827g.github.io/baro/privacy.html.

## 1. Information collected or transmitted

The app needs no account and does not collect your name, contact details or location. Google AdMob sends advertising ID, IP address, device/app information and ad interaction data; Firebase Analytics sends app instance ID, device/app information and anonymous feature-usage events (event name and count — app launch, flashlight toggle, counter/stopwatch use, volume control, transparency and icon size changes, position lock, group settings, icon alignment, etc.). Only event names are sent: detailed values such as counter values, volume/transparency/icon-size numbers, button index, group ID or setting lists are not transmitted. Usage analytics do not include the package names of apps you open or your installed apps list.

## 2. Permissions

`SYSTEM_ALERT_WINDOW` (show floating buttons over other apps), `WRITE_SETTINGS` (brightness control in the system panel), `POST_NOTIFICATIONS` (Android 13+ running notification), `ACCESS_WIFI_STATE`/`ACCESS_NETWORK_STATE` (Wi-Fi/mobile data state), `BLUETOOTH`/`BLUETOOTH_ADMIN`/`BLUETOOTH_CONNECT` (Bluetooth state and toggle on Android 12 and below; `BLUETOOTH_ADMIN` is used on Android 11 and below only to check and control Bluetooth state), installed-apps query on device only (to pick a button app), and camera torch via `CameraManager.setTorchMode` (no camera permission).

## 3. Ads

Google AdMob (bottom banner, rewarded ad, exit-dialog banner). See [Google's partner sites policy](https://policies.google.com/technologies/partner-sites).

**Ad consent in the EEA, UK and Switzerland**: In these regions the app shows a Google UMP (User Messaging Platform) consent form on first launch to ask whether you consent to the processing of personal data for advertising (such as personalized ads). If you decline, every app feature still works; only non-personalized ads may be shown, or no ads may be shown. You can change or withdraw your consent at any time in the app under **Settings › Privacy options** (ad privacy settings; Korean screen `개인정보 보호 설정`).

## 4. Analytics

Google Firebase Analytics is used for anonymous feature-usage statistics (event names and counts only; no counter values, volume/transparency/icon-size numbers, button index, group ID or setting values). See [Firebase Privacy and Security](https://firebase.google.com/support/privacy) and the [Google Privacy Policy](https://policies.google.com/privacy).

## 5. Retention and deletion

User data stays on the device (and exported files where you choose). Some settings may be included in Android device backup; reward-related data is excluded. Uninstalling removes on-device data. Google data follows Google's policies.

## 6. Children

Not directed to children under 13.

## 7. Contact

jdene827@gmail.com
