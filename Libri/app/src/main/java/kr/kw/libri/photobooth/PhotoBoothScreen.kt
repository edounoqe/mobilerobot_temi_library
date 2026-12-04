package kr.kw.libri.photobooth

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kr.kw.libri.common.HoldIdleTimer
import kr.kw.libri.common.LibriScreen

/**
 * 홈의 '네컷 사진' — 들어오자마자 프레임 선택(FrameSelectActivity → 4컷 촬영 → 합성·QR)을 띄운다.
 * 그 화면들이 모두 닫히면 Libri 홈으로 돌아간다.
 * 네컷 사진 화면이 떠 있는 동안에는 Libri 화면을 아무도 만지지 않으므로 대기모드 타이머를 멈춘다.
 */
@Composable
fun PhotoBoothScreen(onExit: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf(false) }     // 네컷 사진 화면이 떠 있는지
    var launched by rememberSaveable { mutableStateOf(false) } // 이 방문에서 한 번 띄웠는지 (다시 그려져도 또 띄우지 않게)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        open = false
        onExit()
    }
    HoldIdleTimer(open)
    BackHandler { onExit() }

    LaunchedEffect(Unit) {
        if (!launched) {
            launched = true
            open = true
            launcher.launch(Intent(context, FrameSelectActivity::class.java))
        }
    }

    // 액티비티가 열리고 닫히는 찰나에 중간 버튼 화면이 깜빡이지 않도록 종이 배경만 유지한다
    LibriScreen(modifier) {}
}