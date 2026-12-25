// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.virtual

import com.gamepad.controller.data.auth.PairTiming
import com.gamepad.controller.data.auth.PairingColors
import com.gamepad.controller.data.model.AboutHardware
import com.gamepad.controller.data.model.AboutIdentity
import com.gamepad.controller.data.model.AboutKeys
import com.gamepad.controller.data.model.DeviceIdentity
import com.gamepad.controller.data.model.FullAbout
import com.gamepad.controller.data.model.PublicAbout
import com.gamepad.controller.platform.AppClock
import com.gamepad.controller.platform.KeyValueStorage
import com.gamepad.controller.platform.PlatformStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.random.Random

/** 虚拟机器人档案持久化接缝：Android 走 SharedPreferences，桌面走 profile 文件。 */
interface VirtualRobotStorage {
    fun read(): String?
    fun write(json: String)
}

/** 复用共享 [KeyValueStorage] 的档案存储，命名空间/键与旧版 Android 保持不变。 */
class KeyValueVirtualRobotStorage(
    private val storage: KeyValueStorage
) : VirtualRobotStorage {
    override fun read(): String? = storage.getString(VirtualRobotManager.KEY_ROBOTS, null)

    override fun write(json: String) {
        storage.putString(VirtualRobotManager.KEY_ROBOTS, json)
    }
}

/**
 * 本机虚拟机器人档案与模拟配对提示的唯一数据源。
 *
 * - 虚拟机器人记录单独持久化，不污染真实绑定；配对成功后由 PairingUseCase
 *   写入带 virtualId 的绑定记录。
 * - 配对提示（序列/6 位码）默认自动创建，不过期；只有手动刷新才生成新的。
 */
class VirtualRobotManager(
    private val storage: VirtualRobotStorage,
    private val clock: () -> Long,
    private val random: Random = Random.Default
) {
    constructor(platformStorage: PlatformStorage, clock: AppClock) : this(
        KeyValueVirtualRobotStorage(platformStorage.open(PREFS_NAME)),
        { clock.nowMs() }
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _profiles = MutableStateFlow(emptyList<VirtualRobotProfile>())
    val profiles: StateFlow<List<VirtualRobotProfile>> = _profiles.asStateFlow()

    private val _debugStates = MutableStateFlow(emptyMap<String, VirtualRobotDebugState>())
    val debugStates: StateFlow<Map<String, VirtualRobotDebugState>> = _debugStates.asStateFlow()

    private val removalListeners = mutableListOf<(Set<String>) -> Unit>()

    /** 虚拟控制通道注册清理回调，机器人档案删除/清空时同步清掉进程内模拟状态。 */
    fun addRemovalListener(listener: (Set<String>) -> Unit) {
        removalListeners += listener
    }

    init {
        val loaded = loadProfiles()
        var changed = false
        val normalized = loaded.map { profile ->
            val ensured = ensurePrompt(profile)
            if (ensured != profile) changed = true
            ensured
        }
        _profiles.value = normalized
        if (changed || normalized.size != loaded.size) persist(normalized)
    }

    fun all(): List<VirtualRobotProfile> = _profiles.value

    fun get(id: String): VirtualRobotProfile? =
        _profiles.value.firstOrNull { it.id == id.trim() }

    fun profileForHost(host: String?): VirtualRobotProfile? {
        val id = VirtualTargets.idFromHost(host) ?: return null
        return get(id)
    }

    fun validateName(raw: String): String? {
        val name = raw.trim()
        if (name.isEmpty()) return "名称不能为空"
        if (name.length > VirtualTargets.NAME_MAX_LENGTH) {
            return "名称最多 ${VirtualTargets.NAME_MAX_LENGTH} 个字符"
        }
        return null
    }

    fun add(rawName: String, nowMs: Long = clock()): VirtualRobotProfile {
        val trimmed = rawName.trim()
        if (trimmed.isNotEmpty()) {
            validateName(trimmed)?.let { throw IllegalArgumentException(it) }
        }
        val current = _profiles.value
        val id = nextId(current)
        val name = trimmed.ifEmpty { "虚拟机器人 $id" }
        val profile = ensurePrompt(
            VirtualRobotProfile(
                id = id,
                name = name,
                createdAtMs = nowMs
            )
        )
        updateProfiles(current + profile)
        return profile
    }

    fun rename(id: String, rawName: String): VirtualRobotProfile? {
        validateName(rawName)?.let { throw IllegalArgumentException(it) }
        val current = _profiles.value
        val index = current.indexOfFirst { it.id == id.trim() }
        if (index < 0) return null
        val updated = current[index].copy(name = rawName.trim())
        updateProfiles(current.toMutableList().also { it[index] = updated })
        return updated
    }

    fun remove(id: String): Boolean {
        val current = _profiles.value
        val target = current.firstOrNull { it.id == id.trim() } ?: return false
        updateProfiles(current.filterNot { it.id == target.id })
        _debugStates.value = _debugStates.value - target.id
        removalListeners.forEach { it(setOf(target.id)) }
        return true
    }

    fun clear(): List<VirtualRobotProfile> {
        val removed = _profiles.value
        updateProfiles(emptyList())
        _debugStates.value = emptyMap()
        if (removed.isNotEmpty()) {
            val ids = removed.map { it.id }.toSet()
            removalListeners.forEach { it(ids) }
        }
        return removed
    }

    /**
     * 手动刷新配对提示：只换当前方式下的码/序列（同会话、重置输错次数）；
     * 若当前没有会话则补建一个。
     */
    fun refreshPrompt(id: String): VirtualRobotProfile? {
        val current = _profiles.value
        val index = current.indexOfFirst { it.id == id.trim() }
        if (index < 0) return null
        val refreshed = regenerateChallenge(current[index].copy(pairingAttempts = 0))
        updateProfiles(current.toMutableList().also { it[index] = refreshed })
        return refreshed
    }

    // ==================== 模拟配对会话 ====================

    fun startSession(host: String?, method: String): VirtualPairingSession? {
        val profile = profileForHost(host) ?: return null
        val normalized = if (method.trim().lowercase() == VirtualMethods.CODE) {
            VirtualMethods.CODE
        } else {
            VirtualMethods.COLOR
        }
        val current = _profiles.value
        val index = current.indexOfFirst { it.id == profile.id }
        var next = profile
        if (next.pairingSessionId.isBlank() || next.pairingMethod != normalized) {
            next = ensurePrompt(next.copy(pairingMethod = normalized, pairingSessionId = newSessionId(next.id)))
            next = regenerateChallenge(next)
        } else {
            next = ensurePrompt(next)
        }
        next = next.copy(pairingAttempts = 0)
        if (index >= 0 && next != current[index]) {
            updateProfiles(current.toMutableList().also { it[index] = next })
        }
        val now = clock()
        val ttl = PROMPT_TTL_SECONDS
        return VirtualPairingSession(
            sessionId = next.pairingSessionId,
            method = next.pairingMethod,
            ttl = ttl,
            expiresAt = now + ttl * 1000L,
            prompt = next
        )
    }

    fun verifyCode(host: String?, sessionId: String, code: String): VirtualVerifyResult {
        val profile = profileForHost(host)
            ?: return VirtualVerifyResult.Failure("PAIR_SESSION_MISMATCH", null)
        if (profile.pairingSessionId.isBlank() || profile.pairingSessionId != sessionId) {
            return VirtualVerifyResult.Failure("PAIR_SESSION_MISMATCH", null)
        }
        if (profile.pairingMethod != VirtualMethods.CODE) {
            return VirtualVerifyResult.Failure("PAIR_SESSION_MISMATCH", null)
        }
        if (code.trim() != profile.pairingCode) {
            return failureWithAttempt(profile, "PAIR_CODE_INVALID")
        }
        return VirtualVerifyResult.Ok(profile)
    }

    fun verifyColors(host: String?, sessionId: String, colors: List<String>): VirtualVerifyResult {
        val profile = profileForHost(host)
            ?: return VirtualVerifyResult.Failure("PAIR_SESSION_MISMATCH", null)
        if (profile.pairingSessionId.isBlank() || profile.pairingSessionId != sessionId) {
            return VirtualVerifyResult.Failure("PAIR_SESSION_MISMATCH", null)
        }
        if (profile.pairingMethod != VirtualMethods.COLOR) {
            return VirtualVerifyResult.Failure("PAIR_SESSION_MISMATCH", null)
        }
        if (colors.map { it.trim().lowercase() } != profile.pairingColors) {
            return failureWithAttempt(profile, "PAIR_COLOR_INVALID")
        }
        return VirtualVerifyResult.Ok(profile)
    }

    fun replayTiming(): PairTiming = PairTiming()

    fun cancelPairing(@Suppress("UNUSED_PARAMETER") host: String?) {
        // 虚拟提示不过期，取消配对不会清除或更换提示；只有手动刷新才换新提示。
    }

    private fun failureWithAttempt(profile: VirtualRobotProfile, code: String): VirtualVerifyResult {
        val attempts = profile.pairingAttempts + 1
        val remaining = (MAX_ATTEMPTS - attempts).coerceAtLeast(0)
        val current = _profiles.value
        val index = current.indexOfFirst { it.id == profile.id }
        if (index >= 0) {
            val updated = current[index].copy(pairingAttempts = attempts)
            updateProfiles(current.toMutableList().also { it[index] = updated })
        }
        return VirtualVerifyResult.Failure(code, remaining)
    }

    // ==================== 虚拟设备身份 / 关于信息 ====================

    fun publicAbout(host: String?): PublicAbout? {
        profileForHost(host) ?: return null
        return PublicAbout(
            server = SERVER_NAME,
            serverVersion = SERVER_VERSION,
            protocolVersion = PROTOCOL_VERSION,
            features = VirtualTargets.FEATURES,
            model = VirtualTargets.MODEL
        )
    }

    fun identity(host: String?): DeviceIdentity? {
        val profile = profileForHost(host) ?: return null
        return DeviceIdentity(
            serial = VirtualTargets.serial(profile.id),
            serialSource = "virtual",
            machineId = VirtualTargets.machineId(profile.id),
            model = profile.model,
            hostname = VirtualTargets.displayName(profile.name),
            identitySource = "virtual",
            server = SERVER_NAME,
            protocolVersion = PROTOCOL_VERSION,
            features = VirtualTargets.FEATURES,
            spkiSha256 = VirtualTargets.deviceSpki(profile.id),
            devicePublicKey = "virtual-device-key-${profile.id}",
            deviceKeySource = "virtual",
            tlsSpkiSha256 = VirtualTargets.tlsSpki(profile.id),
            tlsEnabled = true
        )
    }

    fun fullAbout(host: String?): FullAbout? {
        val profile = profileForHost(host) ?: return null
        val name = VirtualTargets.displayName(profile.name)
        return FullAbout(
            server = SERVER_NAME,
            serverVersion = SERVER_VERSION,
            protocolVersion = PROTOCOL_VERSION,
            features = VirtualTargets.FEATURES,
            identity = AboutIdentity(
                serial = VirtualTargets.serial(profile.id),
                serialSource = "virtual",
                softwareSn = VirtualTargets.softwareSn(profile.id),
                machineId = VirtualTargets.machineId(profile.id),
                model = profile.model,
                hostname = name,
                identitySource = "virtual"
            ),
            keys = AboutKeys(
                spkiSha256 = VirtualTargets.deviceSpki(profile.id),
                devicePublicKey = "virtual-device-key-${profile.id}",
                tlsSpkiSha256 = VirtualTargets.tlsSpki(profile.id)
            ),
            firmwareVersion = null,
            debPackages = emptyList(),
            debPackagesStatus = "unavailable",
            hardware = AboutHardware(ready = true, required = emptyList(), status = emptyMap()),
            product = null
        )
    }

    fun connectionModeLabel(): String = "虚拟连接"

    // ==================== 调试状态 ====================

    fun debug(robotId: String): VirtualRobotDebugState =
        _debugStates.value[robotId] ?: VirtualRobotDebugState(robotId = robotId)

    fun updateDebug(
        robotId: String,
        transform: (VirtualRobotDebugState) -> VirtualRobotDebugState
    ) {
        val current = _debugStates.value
        val next = transform(current[robotId] ?: VirtualRobotDebugState(robotId = robotId))
        _debugStates.value = current + (robotId to next)
    }

    // ==================== 内部 ====================

    private fun loadProfiles(): List<VirtualRobotProfile> {
        val raw = storage.read() ?: return emptyList()
        return runCatching { json.decodeFromString<List<VirtualRobotProfile>>(raw) }
            .getOrDefault(emptyList())
    }

    private fun persist(profiles: List<VirtualRobotProfile>) {
        storage.write(json.encodeToString(profiles))
    }

    private fun updateProfiles(profiles: List<VirtualRobotProfile>) {
        _profiles.value = profiles
        persist(profiles)
    }

    private fun nextId(profiles: List<VirtualRobotProfile>): String {
        val max = profiles.mapNotNull { it.id.toIntOrNull() }.maxOrNull() ?: 0
        return (max + 1).toString()
    }

    private fun newSessionId(robotId: String): String =
        "virtual-session-$robotId-${clock()}-${random.nextInt(1_000_000)}"

    private fun generateCode(): String = random.nextInt(0, 1_000_000).toString().padStart(6, '0')

    private fun generateColors(): List<String> =
        List(PairingColors.ROUNDS) {
            PairingColors.ORDER[random.nextInt(PairingColors.ORDER.size)]
        }

    private fun ensurePrompt(profile: VirtualRobotProfile): VirtualRobotProfile {
        var next = profile
        val method = if (next.pairingMethod == VirtualMethods.CODE) {
            VirtualMethods.CODE
        } else {
            VirtualMethods.COLOR
        }
        if (next.pairingMethod != method) next = next.copy(pairingMethod = method)
        if (next.pairingSessionId.isBlank()) {
            next = next.copy(pairingSessionId = newSessionId(next.id))
        }
        if (next.pairingColors.size != PairingColors.ROUNDS) {
            next = next.copy(pairingColors = generateColors())
        }
        if (!next.pairingCode.matches(CODE_PATTERN)) {
            next = next.copy(pairingCode = generateCode())
        }
        return next
    }

    private fun regenerateChallenge(profile: VirtualRobotProfile): VirtualRobotProfile {
        var next = profile
        if (next.pairingSessionId.isBlank()) {
            next = next.copy(pairingSessionId = newSessionId(next.id))
        }
        return if (next.pairingMethod == VirtualMethods.CODE) {
            next.copy(pairingCode = generateCode())
        } else {
            next.copy(pairingColors = generateColors())
        }
    }

    companion object {
        const val PROMPT_TTL_SECONDS = 365 * 24 * 3600
        const val MAX_ATTEMPTS = 6
        const val SERVER_NAME = "virtual-simulator"
        const val SERVER_VERSION = "virtual-1.0"
        const val PROTOCOL_VERSION = 2
        const val PREFS_NAME = "virtual_robots"
        const val KEY_ROBOTS = "profiles_v1"
        private val CODE_PATTERN = Regex("""\d{6}""")
    }
}
