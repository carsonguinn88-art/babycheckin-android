package com.babycheckin.app.ui.ledger

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.babycheckin.app.data.db.AppDatabase
import com.babycheckin.app.data.db.AppSettingsEntity
import com.babycheckin.app.data.db.CategoryEntity
import com.babycheckin.app.data.db.ChannelEntity
import com.babycheckin.app.data.db.SpaceEntity
import com.babycheckin.app.data.sync.SyncApiClient
import com.babycheckin.app.data.sync.SyncEngine
import com.babycheckin.app.data.sync.PasswordChangeRules
import com.babycheckin.app.data.sync.SyncResult
import com.babycheckin.app.data.sync.SyncScheduler
import com.babycheckin.app.ui.theme.AppDimens
import com.babycheckin.app.ui.theme.BabyColors
import com.babycheckin.app.ui.theme.CleanCard
import com.babycheckin.app.ui.theme.HairlineDivider
import com.babycheckin.app.ui.theme.StatusPill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SyncSettingsScreen(
    db: AppDatabase,
    syncEngine: SyncEngine,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by db.appSettingsDao().observe().collectAsState(initial = null)
    val pendingCount by db.syncDao().observePendingCount().collectAsState(initial = 0)

    val currentSettings = settings ?: AppSettingsEntity()
    val isLoggedIn = currentSettings.serverUrl.isNotBlank() && currentSettings.authToken.isNotBlank()

    var serverUrlInput by remember(currentSettings.serverUrl) {
        mutableStateOf(currentSettings.serverUrl)
    }
    var memberNameInput by remember(currentSettings.memberName) {
        mutableStateOf(currentSettings.memberName)
    }
    var passwordInput by remember { mutableStateOf("") }
    var currentPasswordInput by remember { mutableStateOf("") }
    var newPasswordInput by remember { mutableStateOf("") }
    var confirmPasswordInput by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }

    val lastSyncText = remember(currentSettings.lastSyncAtMillis) {
        val ts = currentSettings.lastSyncAtMillis
        if (ts <= 0L) {
            "从未同步"
        } else {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(ts))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BabyColors.SurfaceBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = AppDimens.ScreenHorizontalPadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(AppDimens.SectionSpacing),
    ) {
        // 状态卡片
        CleanCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "云同步状态",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                StatusPill(
                    text = if (isLoggedIn) {
                        "已连接 · ${currentSettings.memberName.ifBlank { "成员" }}"
                    } else {
                        "未配置"
                    },
                    textColor = if (isLoggedIn) BabyColors.Primary else BabyColors.Warning,
                    bgColor = if (isLoggedIn) BabyColors.PrimarySoft else BabyColors.WarningSoft,
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            HairlineDivider()
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("待同步 Outbox", color = BabyColors.TextSecondary)
                Text(
                    text = "$pendingCount 条",
                    fontWeight = FontWeight.Medium,
                    color = if (pendingCount > 0) BabyColors.Warning else BabyColors.TextPrimary,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("上次同步时间", color = BabyColors.TextSecondary)
                Text(lastSyncText, fontWeight = FontWeight.Medium)
            }
        }

        // 登录与配置表单
        CleanCard {
            Text(
                text = "家庭账号与服务器",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = serverUrlInput,
                onValueChange = { serverUrlInput = it },
                label = { Text("后端地址") },
                placeholder = { Text("https://your-domain.example.com") },
                singleLine = true,
                enabled = !isBusy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = memberNameInput,
                onValueChange = { memberNameInput = it },
                label = { Text("成员昵称") },
                singleLine = true,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = passwordInput,
                onValueChange = { passwordInput = it },
                label = { Text("密码") },
                singleLine = true,
                enabled = !isBusy,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(14.dp))

            Button(
                onClick = {
                    val trimmedUrl = serverUrlInput.trim().trimEnd('/')
                    val trimmedName = memberNameInput.trim()
                    if (trimmedUrl.isEmpty() || trimmedName.isEmpty() || passwordInput.isEmpty()) {
                        onShowMessage("请填写后端地址、成员昵称和密码")
                        return@Button
                    }
                    isBusy = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                val api = SyncApiClient()
                                val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
                                val loginRes = api.login(
                                    baseUrl = trimmedUrl,
                                    name = trimmedName,
                                    password = passwordInput,
                                    device = deviceName,
                                )

                                val existing = db.appSettingsDao().get() ?: AppSettingsEntity()
                                val updatedSettings = existing.copy(
                                    serverUrl = trimmedUrl,
                                    authToken = loginRes.token,
                                    memberId = loginRes.memberId,
                                    memberName = loginRes.memberName,
                                )
                                db.appSettingsDao().upsert(updatedSettings)

                                val spaces = api.fetchSpaces(trimmedUrl, loginRes.token)
                                if (spaces.isNotEmpty()) {
                                    db.spaceDao().upsertAll(
                                        spaces.map { dto ->
                                            SpaceEntity(
                                                id = dto.id,
                                                kind = dto.kind,
                                                name = dto.name,
                                                ownerMemberId = dto.ownerMemberId,
                                                createdAtMillis = dto.createdAtMillis,
                                            )
                                        },
                                    )
                                }

                                val activeSpaceId = updatedSettings.activeSpaceId
                                    .takeIf { id -> id.isNotBlank() && spaces.any { it.id == id } }
                                    ?: spaces.firstOrNull()?.id
                                    ?: "family"

                                if (activeSpaceId != updatedSettings.activeSpaceId) {
                                    db.appSettingsDao().upsert(
                                        updatedSettings.copy(activeSpaceId = activeSpaceId),
                                    )
                                }

                                val meta = api.fetchMeta(trimmedUrl, loginRes.token, activeSpaceId)
                                if (meta.categories.isNotEmpty()) {
                                    db.categoryDao().upsertAll(
                                        meta.categories.map { dto ->
                                            CategoryEntity(
                                                uuid = dto.uuid,
                                                serverId = dto.serverId,
                                                spaceId = dto.spaceId,
                                                name = dto.name,
                                                type = dto.type,
                                                sort = dto.sort,
                                                archived = dto.archived,
                                                createdAtMillis = dto.createdAtMillis,
                                                updatedAtMillis = dto.updatedAtMillis,
                                                deletedAtMillis = dto.deletedAtMillis,
                                                version = dto.version,
                                                serverSeq = dto.serverSeq,
                                            )
                                        },
                                    )
                                }
                                if (meta.channels.isNotEmpty()) {
                                    db.channelDao().upsertAll(
                                        meta.channels.map { dto ->
                                            ChannelEntity(
                                                id = dto.id,
                                                code = dto.code,
                                                name = dto.name,
                                                inStats = dto.inStats,
                                                isDefault = dto.isDefault,
                                                sort = dto.sort,
                                            )
                                        },
                                    )
                                }

                                val syncResult = syncEngine.syncNow(activeSpaceId)
                                SyncScheduler.schedulePeriodic(context)
                                syncResult
                            }
                        }
                        isBusy = false
                        result.onSuccess { syncRes ->
                            passwordInput = ""
                            when (syncRes) {
                                is SyncResult.Success -> onShowMessage(
                                    "登录并同步成功（上传 ${syncRes.pushedCount}，拉取 ${syncRes.pulledCount}）",
                                )
                                is SyncResult.Failure -> onShowMessage("登录成功，但同步失败：${syncRes.error}")
                                SyncResult.NotConfigured -> onShowMessage("登录成功")
                            }
                        }.onFailure { err ->
                            onShowMessage("登录失败：${err.message ?: "未知错误"}")
                        }
                    }
                },
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (isBusy) "处理中..." else "登录并初始化同步")
            }
        }

        // 已登录操作
        if (isLoggedIn) {
            CleanCard {
                Text(
                    text = "同步操作",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = {
                        isBusy = true
                        scope.launch {
                            val activeSpaceId = currentSettings.activeSpaceId.ifBlank { "family" }
                            val syncRes = withContext(Dispatchers.IO) {
                                syncEngine.syncNow(activeSpaceId)
                            }
                            isBusy = false
                            when (syncRes) {
                                is SyncResult.Success -> onShowMessage(
                                    "同步完成（上传 ${syncRes.pushedCount}，拉取 ${syncRes.pulledCount}）",
                                )
                                is SyncResult.Failure -> onShowMessage("同步失败：${syncRes.error}")
                                SyncResult.NotConfigured -> onShowMessage("尚未配置云同步")
                            }
                        }
                    },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("立即同步")
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedButton(
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                val existing = db.appSettingsDao().get() ?: AppSettingsEntity()
                                db.appSettingsDao().upsert(
                                    existing.copy(
                                        authToken = "",
                                        memberId = 0,
                                        memberName = "",
                                    ),
                                )
                            }
                            passwordInput = ""
                            onShowMessage("已退出云同步，本地数据已保留")
                        }
                    },
                    enabled = !isBusy,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = BabyColors.Danger),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("退出云同步")
                }
            }

            // 修改登录密码：成功后所有会话失效，本地需要重新登录
            CleanCard {
                Text(
                    text = "修改登录密码",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = currentPasswordInput,
                    onValueChange = { currentPasswordInput = it },
                    label = { Text("当前密码") },
                    singleLine = true,
                    enabled = !isBusy,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = newPasswordInput,
                    onValueChange = { newPasswordInput = it },
                    label = { Text("新密码（至少 8 位）") },
                    singleLine = true,
                    enabled = !isBusy,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = confirmPasswordInput,
                    onValueChange = { confirmPasswordInput = it },
                    label = { Text("再次输入新密码") },
                    singleLine = true,
                    enabled = !isBusy,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = {
                        val validation = PasswordChangeRules.validate(
                            currentPasswordInput,
                            newPasswordInput,
                            confirmPasswordInput,
                        )
                        if (validation != null) {
                            onShowMessage(validation)
                            return@Button
                        }
                        val baseUrl = currentSettings.serverUrl.trim()
                        val token = currentSettings.authToken.trim()
                        isBusy = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching {
                                    SyncApiClient().changePassword(
                                        baseUrl = baseUrl,
                                        token = token,
                                        currentPassword = currentPasswordInput,
                                        newPassword = newPasswordInput,
                                    )
                                }
                            }
                            isBusy = false
                            result.onSuccess {
                                val latest = db.appSettingsDao().get() ?: AppSettingsEntity()
                                db.appSettingsDao().upsert(latest.copy(authToken = ""))
                                currentPasswordInput = ""
                                newPasswordInput = ""
                                confirmPasswordInput = ""
                                passwordInput = ""
                                onShowMessage("密码已修改，请用新密码重新登录")
                            }.onFailure { err ->
                                onShowMessage("修改失败：${err.message ?: "未知错误"}")
                            }
                        }
                    },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("修改密码")
                }
            }
        }
    }
}
