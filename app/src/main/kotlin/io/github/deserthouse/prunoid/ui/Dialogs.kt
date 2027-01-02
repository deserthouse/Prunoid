package io.github.deserthouse.prunoid.ui

import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.BasicAlertDialogOverride
import androidx.compose.material3.BasicAlertDialogOverrideScope
import androidx.compose.material3.ExperimentalMaterial3ComponentOverrideApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import io.github.deserthouse.prunoid.R

/**
 * 批辛（X1）：确认框的窗口。M3 的 AlertDialog 默认开一个按内容定宽的浮动窗口，由系统暗化背景
 * （FLAG_DIM_BEHIND）；系统对带这种暗化的窗口一律显示浅色状态栏图标，关闭动画期间暗化先撤、图标还是白的，
 * 浅色主题下关掉确认框的那一下状态栏就闪白（0.35.2 查清成因）。这里经 LocalBasicAlertDialogOverride 接管
 * BasicAlertDialog 的宿主：窗口铺满屏幕、遮罩自己画（底部面板就是这么做的，没有这个问题），状态栏图标的
 * 明暗与主窗口一致，整个开关过程里不变。面板本身仍是 M3 的 AlertDialogContent（外观不动）。
 * 宽度沿用平台对 wrap-content 对话框的首选宽度（config_prefDialogWidth = 320dp）——此前确认框就是这个宽度；
 * 窄于此的屏幕上贴边留 16dp。
 */
@OptIn(ExperimentalMaterial3ComponentOverrideApi::class)
internal object ScrimAlertDialogOverride : BasicAlertDialogOverride {
    private val ScrimColor = Color.Black.copy(alpha = 0.32f)   // M3 面板的遮罩浓度（系统的暗化是 60%）
    private val PreferredDialogWidth = 320.dp
    private val DialogMinWidth = 280.dp                         // M3 的 DialogMinWidth

    @Composable
    override fun BasicAlertDialogOverrideScope.BasicAlertDialog() {
        val dark = isDark()
        val pane = stringResource(R.string.a11y_dialog_pane)
        Dialog(
            onDismissRequest = onDismissRequest,
            properties = DialogProperties(
                dismissOnBackPress = properties.dismissOnBackPress,
                securePolicy = properties.securePolicy,
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
                // 窗口是全屏的，平台眼里的“外部”不存在；点遮罩关闭在下面自己做
                dismissOnClickOutside = false,
            )
        ) {
            val view = LocalView.current
            // 这段效果在 Dialog.show() 之前执行（内容组合先于父组合的 show）：暗化标志来自窗口主题，这里去掉
            DisposableEffect(view) {
                (view.parent as? DialogWindowProvider)?.window?.let { w ->
                    w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    w.setWindowAnimations(R.style.AppDialogAnimation)
                }
                onDispose { }
            }
            // 状态栏图标的明暗：窗口的 insets 状态变化时系统会重置，所以每次重组再设一遍
            SideEffect {
                (view.parent as? DialogWindowProvider)?.window?.let { w ->
                    w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    WindowCompat.getInsetsController(w, view).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                    }
                }
            }
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier.fillMaxSize().background(ScrimColor)
                        .pointerInput(onDismissRequest, properties.dismissOnClickOutside) {
                            if (properties.dismissOnClickOutside) detectTapGestures { onDismissRequest() }
                        }
                )
                Box(
                    Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    // 面板上的点按在这里吃掉（面板本身不可点，不拦就会穿到遮罩层变成“点外部关闭”）；
                    // 不能放在外面那层全屏盒子上——那样落在遮罩上的点按也会被吃掉
                    Box(
                        modifier.sizeIn(minWidth = DialogMinWidth, maxWidth = PreferredDialogWidth)
                            .pointerInput(Unit) { detectTapGestures { } }
                            .then(Modifier.semantics { paneTitle = pane }),
                        propagateMinConstraints = true,
                    ) {
                        content()
                    }
                }
            }
        }
    }
}
