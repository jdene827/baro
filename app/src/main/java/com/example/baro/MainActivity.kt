package com.example.baro

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.example.baro.ui.theme.BaroTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppPrefs.ensureReviewFirstOpenTime(this)
        AppPrefs.recordDailyAppOpened(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        // UMP 동의 정보 갱신 → 동의가 필요한 지역(EEA·영국·스위스 등)에서만 공식 동의 양식을 띄운다.
        // 광고 초기화·요청은 동의가 확정된 뒤 ConsentManager 가드 안에서만 실행된다.
        ConsentManager.gatherConsent(this)
        setContent {
            BaroTheme {
                // A surface container using the 'background' color from the theme
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    FloatingAppScreen()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        AppPrefs.recordDailyAppOpened(this)
    }
}