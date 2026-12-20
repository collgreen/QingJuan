package studio.hikari.camera

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import java.io.File
import java.util.Locale

// Automatic checks only light up the menu. Never interrupt a shot or start a download.
@Composable internal fun updatePanel(foreground:Boolean,open:Boolean,developing:Boolean,close:()->Unit):Boolean {
    val context=LocalContext.current
    val prefs=remember { context.getSharedPreferences("updates",Context.MODE_PRIVATE) }
    var available by remember { mutableStateOf(newer(prefs.getString("version",null).orEmpty())) }
    fun rememberRelease(release:AppRelease) {
        available=newer(release.version)
        prefs.edit().putString("version",release.version).putLong("checked",System.currentTimeMillis()).apply()
    }
    LaunchedEffect(foreground,open) {
        if (!foreground || open) return@LaunchedEffect
        delay(5000)
        withContext(Dispatchers.IO) {
            File(context.cacheDir,"updates/QingJuan-${BuildConfig.VERSION_NAME}.apk").delete()
        }
        val now=System.currentTimeMillis()
        if (now-prefs.getLong("checked",0) in 0L until 86_400_000L ||
            now-prefs.getLong("attempt",0) in 0L until 3_600_000L) return@LaunchedEffect
        prefs.edit().putLong("attempt",now).apply()
        try { rememberRelease(AppUpdates.check()) }
        catch (e:CancellationException) { throw e }
        catch (_:Exception) { /* Offline shooting is unaffected. */ }
    }
    if (open) UpdateDialog(developing,::rememberRelease,close)
    return available
}

private sealed interface UpdateState {
    data object Checking:UpdateState
    data object Current:UpdateState
    data class Offered(val release:AppRelease):UpdateState
    data class Loading(val percent:Int):UpdateState
    data class Ready(val apk:File,val permission:Boolean=false,val message:String?=null):UpdateState
    data class Error(val message:String):UpdateState
}

@Composable private fun UpdateDialog(developing:Boolean,checked:(AppRelease)->Unit,close:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var state by remember { mutableStateOf<UpdateState>(UpdateState.Checking) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        state=UpdateState.Checking
        try {
            val release=AppUpdates.check()
            checked(release)
            state=if (newer(release.version)) UpdateState.Offered(release) else UpdateState.Current
        } catch (e:CancellationException) { throw e }
        catch (_:Exception) { state=UpdateState.Error("暂时无法连接更新服务，请检查网络后重试。") }
    }
    fun download(release:AppRelease) {
        state=UpdateState.Loading(0)
        scope.launch {
            try {
                val apk=AppUpdates.download(context.applicationContext,release) { state=UpdateState.Loading(it) }
                state=UpdateState.Ready(apk,!context.packageManager.canRequestPackageInstalls())
            } catch (e:CancellationException) { throw e }
            catch (_:InsufficientSpace) { state=UpdateState.Error("存储空间不足，请清理后重试。") }
            catch (_:InvalidUpdate) { state=UpdateState.Error("安装包校验未通过。请确认当前晴卷来自同一发布者，再重试。") }
            catch (_:Exception) { state=UpdateState.Error("下载未完成，请检查网络和存储空间后重试。") }
        }
    }
    fun install(apk:File) {
        if (!apk.isFile) { state=UpdateState.Error("安装包已清理，请重新下载。") ; return }
        try {
            val uri=FileProvider.getUriForFile(context,"${context.packageName}.updates",apk)
            context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri,"application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        } catch (_:Exception) { state=UpdateState.Ready(apk,message="无法打开系统安装程序，请检查系统设置后重试。") }
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val ready=state as? UpdateState.Ready ?: return@rememberLauncherForActivityResult
        if (!context.packageManager.canRequestPackageInstalls()) state=ready.copy(permission=true)
        else {
            state=ready.copy(permission=false,message=null)
            if (!developing) install(ready.apk)
        }
    }
    val current=state
    AlertDialog(onDismissRequest=close,containerColor=ink,
        title={ Text(when(current) {
            is UpdateState.Offered -> "晴卷 ${current.release.version}"
            is UpdateState.Loading -> if (current.percent==100) "正在校验安装包" else "正在下载更新"
            is UpdateState.Ready -> "更新已就绪"
            UpdateState.Current -> "已是最新版本"
            else -> "检查更新"
        },color=paper) },
        text={ Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text("当前版本  ${BuildConfig.VERSION_NAME}",color=paper.copy(.7f),fontSize=14.sp)
            when (current) {
                UpdateState.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth())
                UpdateState.Current -> Unit
                is UpdateState.Error -> Text(current.message,color=paper)
                is UpdateState.Offered -> {
                    val size=String.format(Locale.ROOT,"%.1f",current.release.size/1_000_000.0)
                    Text("从 GitHub 发布页下载安装包（$size MB）。下载完成后由系统确认安装。",color=paper)
                }
                is UpdateState.Loading -> {
                    LinearProgressIndicator(progress={ current.percent/100f },modifier=Modifier.fillMaxWidth())
                    Text("${current.percent}%",color=paper)
                }
                is UpdateState.Ready -> Text(when {
                    developing -> "请等照片显影完成后再安装。"
                    current.message!=null -> current.message
                    current.permission -> "请在系统设置中允许晴卷安装应用，返回后继续安装。"
                    else -> "安装包已通过校验。安装时晴卷会暂时关闭。"
                },color=paper)
            }
        } },
        confirmButton={ when (current) {
            UpdateState.Current -> TextButton(onClick=close) { Text("完成") }
            is UpdateState.Offered -> TextButton(onClick={ download(current.release) }) { Text("下载更新") }
            is UpdateState.Error -> TextButton(onClick={ attempt++ }) { Text("重试") }
            is UpdateState.Ready -> TextButton(enabled=!developing,onClick={
                if (context.packageManager.canRequestPackageInstalls()) install(current.apk)
                else try {
                    permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:${context.packageName}")))
                } catch (_:Exception) { state=current.copy(message="请从系统设置为晴卷开启「安装未知应用」权限。") }
            }) { Text(if (current.permission) "去设置" else "安装更新") }
            else -> Unit
        } },
        dismissButton={ if (current!=UpdateState.Current) TextButton(onClick=close) {
            Text(if (current is UpdateState.Loading) "取消下载" else "关闭",color=paper.copy(.75f))
        } })
}
