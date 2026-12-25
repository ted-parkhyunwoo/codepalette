# Legacy Swim Reader

`Samsung Health SDK for Android` 1.5.1 기반의 독립 테스트 앱입니다. 기존 `swim_lane` 프로젝트와 무관합니다.

## 필요한 SDK (저장소에 없음)

삼성의 SDK 파일은 이 저장소에 넣지 않습니다. 빌드하기 전에 직접 받아 넣어야 합니다.

1. [삼성 개발자 사이트](https://developer.samsung.com/health/android/overview.html)에서 `Samsung Health SDK for Android` 1.5.1을 받습니다. (`samsung-health-sdk-for-android-20241205.zip`)
2. 압축을 풀어 `data-1.5.1/libs/samsung-health-data-1.5.1.aar`를 `app/libs/`에 넣습니다.

`HealthConstants.Exercise` 및 `HealthDataStore`가 포함된 구형 API입니다.

## 실행

Android Studio에서 이 폴더를 프로젝트로 열고 Gradle Sync 후 Galaxy 기기에 설치합니다.

1. 삼성 헬스 연결
2. 운동 데이터 읽기 권한 허용
3. 최근 수영 기록 읽기

최근 운동 200건을 시작 시간 내림차순으로 읽고, `additional`에 `pool_length` 또는 `lengths`가 포함된 가장 최신 항목을 수영 기록으로 선택합니다. 원본 `additional` 문자열을 그대로 화면에 출력합니다.

## 확인할 점

- 실제 삼성 헬스 앱이 설치된 Galaxy 기기에서 테스트해야 합니다.
- SDK 1.5.1 연결이 현재 삼성 헬스 버전/정책에서 허용되는지는 기기에서 확인해야 합니다.
- `additional`이 압축/인코딩된 값으로 반환되거나 데이터 접근이 거부되면 화면의 오류 및 원본 출력 결과를 확인합니다.
