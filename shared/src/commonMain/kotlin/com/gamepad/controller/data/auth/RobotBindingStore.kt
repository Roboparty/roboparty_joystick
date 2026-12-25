// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import com.gamepad.controller.data.model.DeviceIdentity
import com.gamepad.controller.platform.KeyValueStorage
import com.gamepad.controller.platform.currentEpochMillis
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * App 与多台机器人的绑定记录。
 *
 * 每台机器人保存自己的 serial/设备公钥/TLS pin 与 host:port；本地删除某条
 * 绑定只影响本机，不会清除 App 密钥，也不会影响其他已配对机器人的绑定。
 * 旧版单绑定存储在首次读取时自动迁移到 v2 列表并保持为当前选择。
 */
interface RobotBindingStorage {
    fun getString(key: String, defValue: String?): String?
    fun getInt(key: String, defValue: Int): Int
    fun getLong(key: String, defValue: Long): Long
    fun putString(key: String, value: String?)
    fun putInt(key: String, value: Int)
    fun putLong(key: String, value: Long)
    fun remove(key: String)
    fun clear()
}

/** 复用共享 [KeyValueStorage] 的绑定存储；Android 走 SharedPreferences 文件，桌面走 profile 文件。 */
class KeyValueRobotBindingStorage(
    private val storage: KeyValueStorage
) : RobotBindingStorage {
    override fun getString(key: String, defValue: String?): String? =
        storage.getString(key, defValue) ?: defValue

    override fun getInt(key: String, defValue: Int): Int =
        if (storage.contains(key)) storage.getInt(key, defValue) else defValue

    override fun getLong(key: String, defValue: Long): Long =
        if (storage.contains(key)) storage.getLong(key, defValue) else defValue

    override fun putString(key: String, value: String?) {
        if (value == null) storage.remove(key) else storage.putString(key, value)
    }

    override fun putInt(key: String, value: Int) = storage.putInt(key, value)

    override fun putLong(key: String, value: Long) = storage.putLong(key, value)

    override fun remove(key: String) = storage.remove(key)

    override fun clear() = storage.clear()
}

class RobotBindingStore(
    private val prefs: RobotBindingStorage
) {

    @Serializable
    data class Binding(
        val serial: String = "",
        val softwareSn: String = "",
        val machineId: String = "",
        val spkiSha256: String = "",
        val tlsSpkiSha256: String = "",
        val host: String = "",
        val port: Int = DEFAULT_PORT,
        val boundAt: Long = 0L,
        /** 最近一次真实连接成功时间（本地事件时间戳，用于区分“最近使用”）。 */
        val lastUsedAt: Long = 0L,
        /** 最近一次经鉴权 /api/about 读取到的真实设备信息，仅用于离线历史/详情展示。 */
        val hostname: String = "",
        val model: String = "",
        val firmwareVersion: String = "",
        /** 非空表示这是本机虚拟机器人的绑定；关闭开发者模式时从界面隐藏。 */
        val virtualId: String = ""
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun loadAll(): List<Binding> {
        val raw = prefs.getString(KEY_BINDINGS, null)
        if (raw != null) {
            return runCatching {
                json.decodeFromString<List<Binding>>(raw)
            }.getOrDefault(emptyList())
        }
        return migrateLegacy()
    }

    /** 当前选中的机器人；没有显式选择时取第一条。 */
    fun load(): Binding? {
        val all = loadAll()
        if (all.isEmpty()) return null
        val active = prefs.getString(KEY_ACTIVE, null)
        return all.firstOrNull { bindingKey(it) == active } ?: all.first()
    }

    fun find(ref: String): Binding? {
        val key = ref.trim()
        if (key.isEmpty()) return null
        return loadAll().firstOrNull {
            it.serial == key || it.host == key || "${it.host}:${it.port}" == key ||
                bindingKey(it) == key
        }
    }

    /** 按 host:port 找对应机器人；找不到时回落到当前选择。 */
    fun bindingFor(host: String, port: Int): Binding? {
        val all = loadAll()
        if (all.isEmpty()) return null
        return all.firstOrNull { it.host == host && it.port == port }
            ?: all.firstOrNull { it.host == host && it.port == DEFAULT_PORT }
            ?: load()
    }

    fun select(ref: String): Binding? {
        val binding = find(ref) ?: return null
        prefs.putString(KEY_ACTIVE, bindingKey(binding))
        return binding
    }

    fun savePairing(
        serial: String,
        machineId: String,
        deviceSpkiSha256: String,
        tlsSpkiSha256: String,
        host: String,
        port: Int = DEFAULT_PORT,
        softwareSn: String = "",
        hostname: String = "",
        model: String = "",
        virtualId: String = ""
    ): Binding {
        val binding = Binding(
            serial = serial,
            softwareSn = softwareSn,
            machineId = machineId,
            spkiSha256 = deviceSpkiSha256,
            tlsSpkiSha256 = tlsSpkiSha256,
            host = host,
            port = port,
            boundAt = currentEpochMillis(),
            hostname = hostname,
            model = model,
            virtualId = virtualId
        )
        val updated = loadAll()
            .filterNot { it.serial == serial || (it.host == host && it.port == port) }
            .toMutableList()
        updated.add(binding)
        writeStored(updated)
        prefs.putString(KEY_ACTIVE, bindingKey(binding))
        return binding
    }

    fun save(identity: DeviceIdentity, host: String, port: Int = DEFAULT_PORT) {
        savePairing(
            serial = identity.serial,
            machineId = identity.machineId,
            deviceSpkiSha256 = identity.spkiSha256.orEmpty(),
            tlsSpkiSha256 = identity.tlsSpkiSha256.orEmpty(),
            host = host,
            port = port
        )
    }

    /** 缓存最近一次真实设备信息；只更新非空字段，不改绑定身份/当前选择。 */
    fun updateAbout(
        ref: String,
        hostname: String? = null,
        model: String? = null,
        firmwareVersion: String? = null
    ): Binding? {
        val target = find(ref) ?: return null
        val key = bindingKey(target)
        val all = loadAll()
        val index = all.indexOfFirst { bindingKey(it) == key }
        if (index < 0) return null
        val updated = all[index].copy(
            hostname = hostname?.trim()?.takeIf { it.isNotEmpty() } ?: all[index].hostname,
            model = model?.trim()?.takeIf { it.isNotEmpty() } ?: all[index].model,
            firmwareVersion = firmwareVersion?.trim()?.takeIf { it.isNotEmpty() }
                ?: all[index].firmwareVersion
        )
        writeStored(all.toMutableList().also { it[index] = updated })
        return updated
    }

    /**
     * 记录真实连接成功对应的绑定最近使用时间：优先按已校验身份 serial 精确匹配；
     * 没有 serial 时只接受 host/port 精确匹配，不落到当前选择（避免误标另一台机器人）。
     */
    fun markUsedForConnection(
        host: String,
        port: Int,
        serial: String,
        atMs: Long = currentEpochMillis()
    ): Binding? {
        val all = loadAll()
        if (all.isEmpty()) return null
        val target = if (serial.isNotBlank()) {
            all.firstOrNull { it.serial == serial }
        } else {
            all.firstOrNull { it.host == host && it.port == port }
                ?: all.firstOrNull { it.host == host && it.port == DEFAULT_PORT }
        } ?: return null
        return markUsed(bindingKey(target), atMs)
    }

    /** 记录某台机器人最近一次真实连接成功的时间（不改身份/当前选择）。 */
    fun markUsed(ref: String, atMs: Long = currentEpochMillis()): Binding? {
        val target = find(ref) ?: return null
        val key = bindingKey(target)
        val all = loadAll()
        val index = all.indexOfFirst { bindingKey(it) == key }
        if (index < 0) return null
        val updated = all[index].copy(lastUsedAt = atMs)
        writeStored(all.toMutableList().also { it[index] = updated })
        return updated
    }

    /** 只解除本机某台机器人的绑定，保留当前选择（若删除的是当前项则切到剩余第一条）。 */
    fun remove(ref: String): Boolean {
        val target = find(ref) ?: return false
        val remaining = loadAll().filterNot { bindingKey(it) == bindingKey(target) }
        writeStored(remaining)
        val active = prefs.getString(KEY_ACTIVE, null)
        if (active == bindingKey(target)) {
            val next = remaining.firstOrNull()?.let { bindingKey(it) }
            if (next == null) prefs.remove(KEY_ACTIVE) else prefs.putString(KEY_ACTIVE, next)
        }
        return true
    }

    /** 删除全部虚拟机器人绑定，保留真实机器人绑定；若当前选择被删则切到剩余第一条。 */
    fun removeVirtualBindings(): List<Binding> {
        val all = loadAll()
        val removed = all.filter { it.virtualId.isNotBlank() }
        if (removed.isEmpty()) return emptyList()
        val remaining = all.filter { it.virtualId.isBlank() }
        writeStored(remaining)
        val active = prefs.getString(KEY_ACTIVE, null)
        if (removed.any { bindingKey(it) == active }) {
            val next = remaining.firstOrNull()?.let { bindingKey(it) }
            if (next == null) prefs.remove(KEY_ACTIVE) else prefs.putString(KEY_ACTIVE, next)
        }
        return removed
    }

    /** 清除本机全部机器人绑定；不触碰 App 密钥。 */
    fun clear() {
        prefs.clear()
    }

    private fun writeStored(bindings: List<Binding>) {
        prefs.putString(KEY_BINDINGS, json.encodeToString(bindings))
    }

    private fun migrateLegacy(): List<Binding> {
        val serial = prefs.getString(KEY_LEGACY_SERIAL, null) ?: return emptyList()
        val legacy = Binding(
            serial = serial,
            softwareSn = prefs.getString(KEY_LEGACY_SOFTWARE_SN, "").orEmpty(),
            machineId = prefs.getString(KEY_LEGACY_MACHINE, "").orEmpty(),
            spkiSha256 = prefs.getString(KEY_LEGACY_SPKI, "").orEmpty(),
            tlsSpkiSha256 = prefs.getString(KEY_LEGACY_TLS_SPKI, "").orEmpty(),
            host = prefs.getString(KEY_LEGACY_HOST, "").orEmpty(),
            port = prefs.getInt(KEY_LEGACY_PORT, 0).takeIf { it > 0 } ?: DEFAULT_PORT,
            boundAt = prefs.getLong(KEY_LEGACY_BOUND_AT, 0L)
        )
        writeStored(listOf(legacy))
        prefs.putString(KEY_ACTIVE, bindingKey(legacy))
        prefs.remove(KEY_LEGACY_SERIAL)
        prefs.remove(KEY_LEGACY_SOFTWARE_SN)
        prefs.remove(KEY_LEGACY_MACHINE)
        prefs.remove(KEY_LEGACY_SPKI)
        prefs.remove(KEY_LEGACY_TLS_SPKI)
        prefs.remove(KEY_LEGACY_HOST)
        prefs.remove(KEY_LEGACY_PORT)
        prefs.remove(KEY_LEGACY_BOUND_AT)
        return listOf(legacy)
    }

    companion object {
        const val DEFAULT_PORT = 9000
        const val PREFS_NAME = "robot_binding"
        private const val KEY_BINDINGS = "bindings_v2"
        private const val KEY_ACTIVE = "active_binding"
        private const val KEY_LEGACY_SERIAL = "serial"
        private const val KEY_LEGACY_SOFTWARE_SN = "software_sn"
        private const val KEY_LEGACY_MACHINE = "machine_id"
        private const val KEY_LEGACY_SPKI = "spki_sha256"
        private const val KEY_LEGACY_TLS_SPKI = "tls_spki_sha256"
        private const val KEY_LEGACY_HOST = "host"
        private const val KEY_LEGACY_PORT = "port"
        private const val KEY_LEGACY_BOUND_AT = "bound_at"

        fun bindingKey(binding: Binding): String =
            if (binding.serial.isNotBlank()) binding.serial else "${binding.host}:${binding.port}"
    }
}
