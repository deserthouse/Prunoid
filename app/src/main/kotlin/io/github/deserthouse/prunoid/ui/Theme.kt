package io.github.deserthouse.prunoid.ui

import android.os.Build
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ComponentOverrideApi
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalBasicAlertDialogOverride
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.deserthouse.prunoid.core.rules.Safety

// 安全四级语义色：固定色相、container/onContainer 成对、暗色降 tone 不换色相。
// 不随动态取色漂移——它们承载含义；色不单独表意，徽标必须带图标+文字。
data class SafetyColors(val container: Color, val onContainer: Color)

private val SafeLight = SafetyColors(Color(0xFFB9F2C4), Color(0xFF003912))
private val SafeDark = SafetyColors(Color(0xFF1E5025), Color(0xFFB9F2C4))
private val CautionLight = SafetyColors(Color(0xFFFFDCBE), Color(0xFF4A2800))
private val CautionDark = SafetyColors(Color(0xFF553F1D), Color(0xFFFFDCBE))
private val RiskyLight = SafetyColors(Color(0xFFFFDAD5), Color(0xFF410001))
private val RiskyDark = SafetyColors(Color(0xFF5C1A14), Color(0xFFFFDAD5))
private val UnknownLight = SafetyColors(Color(0xFFE3E2E6), Color(0xFF45464B))
private val UnknownDark = SafetyColors(Color(0xFF3A3A3F), Color(0xFFE3E2E6))

// 无 root 警示条（fixed 橙系）
val WarnContainerLight = Color(0xFFFFE3C4)
val WarnOnContainerLight = Color(0xFF4A2E00)
val WarnContainerDark = Color(0xFF52431F)
val WarnOnContainerDark = Color(0xFFFFE3C4)

// 暗色下品牌矢量头像的托底浅灰（深色品牌矢量在暗色卡上黑对黑不可见——批U1）
val BrandTileDark = Color(0xFFC6C4CE)

// 批甲 A12：单色品牌矢量的固定前景。这类矢量（assets/icons/lib_icons_mono.json）根节点带
// ?android:attr/colorControlNormal，颜色随窗口主题解析而不是 MaterialTheme——深色下变白，落在
// BrandTileDark 浅托底上只剩 1.48:1；ModalBottomSheet 另开 Dialog 窗口，同一图标进档案面板又换一个
// 颜色（亮暗都只剩 1.0~1.3:1）。托底亮暗两套都是浅色，前景恒用深色墨；多色矢量不走这里（tint 会染色）。
val BrandInk = Color(0xFF1D1B20)

// 形状 role 化（批Q1）：替代散布的手写圆角。胶囊一律 CircleShape。
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

// 动效规格（批Q2）："克制 100~500ms tween"契约的代码载体；图表入场单独放行 600ms。
// 批V8（ME-06）：导航运动规则唯一事实源——根 tab 间=瞬时切换（同层高频切换不做过渡），
// 目的地进出=Crossfade(MotionTokens.fastFloat)；新导航代码不得另起规格。
// 批V8（ME-08）：表面内容边距唯一规则——全屏页面横向 16dp；ModalBottomSheet 横向 20dp。
object MotionTokens {
    const val FAST_MS = 150
    const val SHEET_MS = 300
    const val CHART_MS = 600
    // 常用类型直接给命名 token，调用点免显式泛型
    val fastFloat: TweenSpec<Float> = tween(FAST_MS, easing = FastOutSlowInEasing)
    val fastSize: TweenSpec<androidx.compose.ui.unit.IntSize> = tween(FAST_MS, easing = FastOutSlowInEasing)
    fun <T> sheet(): TweenSpec<T> = tween(SHEET_MS, easing = FastOutSlowInEasing)
    fun <T> chart(): TweenSpec<T> = tween(CHART_MS, easing = FastOutSlowInEasing)
}

/** 批F3/PD4：暗色判断唯一出口——UI 层不再直接调 isSystemInDarkTheme */
@Composable
fun isDark(): Boolean = isSystemInDarkTheme()

fun safetyColors(s: Safety, darkTheme: Boolean): SafetyColors = when (s) {
    Safety.SAFE -> if (darkTheme) SafeDark else SafeLight
    Safety.CAUTION -> if (darkTheme) CautionDark else CautionLight
    Safety.RISKY -> if (darkTheme) RiskyDark else RiskyLight
    Safety.UNKNOWN -> if (darkTheme) UnknownDark else UnknownLight
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3ComponentOverrideApi::class)
@Composable
fun SdkPrunerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    // 批O3（AUDIT PR-04）：minSdk 31 下 SDK_INT >= S 恒真——动态色回退分支不可达，清理
    val colorScheme =
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        shapes = AppShapes,
        motionScheme = MotionScheme.expressive(),
    ) {
        // 批辛（X1）：全应用的确认框都换成自带遮罩的全屏窗口（见 Dialogs.kt），关掉确认框后状态栏不再闪白
        CompositionLocalProvider(LocalBasicAlertDialogOverride provides ScrimAlertDialogOverride) {
            content()
        }
    }
}
