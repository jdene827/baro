# Android 15 Edge-to-Edge 인셋 및 시스템 바 규칙

- **시스템 바 스타일**: 시스템 다크 모드 설정과 무관하게 다크 UI에 맞추어 밝은(흰색) 아이콘이 항상 고정되도록 `MainActivity`에서 `enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT), navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT))`만 사용합니다.
- **지원 중단 창 API 금지**: `Window.setStatusBarColor`, `Window.setNavigationBarColor`, `View.setSystemUiVisibility`, `Resources.displayMetrics.widthPixels`(창 폭 계산 목적) 등의 지원 중단 API를 사용하지 않습니다.
- **Scaffold**: `contentWindowInsets = WindowInsets.safeDrawing`을 명시하고, 가로 모드 컷아웃 대응을 위해 modifier에 `.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))`을 적용합니다.
- **bottomBar (하단 배너)**: 배경색이 시스템 내비게이션 바 영역까지 채워지도록 `navigationBarsPadding()`을 포함하며 인셋이 이중 적용되지 않도록 합니다.
- **본문 LazyColumn 및 IME**: Scaffold의 `innerPadding`을 온전히 적용하며 텍스트 입력창 가림 방지를 위해 `.imePadding()`을 결합합니다.
- **종료 다이얼로그**: `usePlatformDefaultWidth = false` 환경에서 시스템 바 침범 방지를 위해 다이얼로그 Surface에 `Modifier.windowInsetsPadding(WindowInsets.safeDrawing)`을 적용합니다.
- **광고 배너 너비 및 바텀시트**: 하단 배너 광고는 화면 전체 폭(displayMetrics) 대신 레이아웃 제약(`BoxWithConstraints`의 `maxWidth`)을 기반으로 적응형 폭을 계산하고, 바텀시트는 화면 방향에 의존하지 않도록 `Modifier.fillMaxHeight(0.85f)` 비율 제약을 적용합니다.
