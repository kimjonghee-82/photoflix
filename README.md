# 포토플릭스

구글포토 공유 영상을 넷플릭스처럼 보는 안드로이드 앱.

- `app.html` 앱이 자동 업데이트로 받아 가는 파일. **main에 올리면 바로 배포됩니다.**
- `Index.html`, `Code.gs` 원본. `android/make-assets.js`가 합쳐 `app.html`을 만듭니다.
- `android/` 앱 껍데기(웹뷰, 전체 화면, 크롬캐스트 통신, 업데이트). `android/build.sh`로 APK를 만듭니다.
- `test/` Robolectric 시험.

## 업데이트 올리기
1. `Index.html` 또는 `Code.gs`를 고칩니다.
2. `android/make-assets.js`의 `VERSION`을 1 올립니다.
3. `mkdir -p android/assets && node android/make-assets.js` 후 `app.html`까지 커밋해 main에 푸시합니다.

앱 뼈대(`android/`)를 고쳤을 때는 `AndroidManifest.xml`의 versionCode도 올리고 `android/build.sh`를 돌린 뒤
`release/`까지 푸시합니다. 앱에 "새 앱이 나왔어요"가 뜨고 앱 안에서 설치됩니다.

구글 공유 페이지를 읽는 비공식 방식이라 구글이 구조를 바꾸면 `Code.gs`의 `parseShare_`를 고쳐야 합니다.
개인 영상 링크(`seed.json`), 서명 키(`release.jks`)는 올리지 마세요.
