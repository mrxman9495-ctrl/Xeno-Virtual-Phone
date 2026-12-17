package com.xeno.virtualphone

import java.io.File

/**
 * Optional root helpers. Uses existing root only (KernelSU / Magisk / APatch);
 * never tries to root the phone. Temporary (jailbreak/LKM) root is lost on
 * restart, but a second Android user created with it stays on the phone.
 */
object Root {

    data class Info(val available: Boolean, val manager: String)

    fun detect(): Info {
        val managers = mutableListOf<String>()
        if (File("/data/adb/ksu").exists() || File("/data/adb/ksud").exists()) managers.add("KernelSU")
        if (File("/data/adb/magisk").exists()) managers.add("Magisk")
        if (File("/data/adb/ap").exists() || File("/data/adb/apatch").exists()) managers.add("APatch")
        val su = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/data/adb/ksu/bin/su")
            .firstOrNull { File(it).exists() }
        return Info(managers.isNotEmpty() || su != null,
            managers.joinToString(" + ").ifEmpty { if (su != null) "su" else "নাই" })
    }

    /** Runs a command via su. Returns (exitCode, output). */
    fun runSu(command: String, timeoutSec: Long = 60): Pair<Int, String> {
        return try {
            val proc = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
            val out = StringBuilder()
            val reader = Thread {
                try { proc.inputStream.bufferedReader().forEachLine { synchronized(out) { out.append(it).append('\n') } } }
                catch (e: Exception) {}
            }
            reader.start()
            val finished = proc.waitFor(timeoutSec, java.util.concurrent.TimeUnit.SECONDS)
            if (!finished) { proc.destroyForcibly(); return -1 to "Timeout: root permission দেওয়া হয়নি বা command আটকে গেছে" }
            reader.join(2000)
            proc.exitValue() to out.toString().trim()
        } catch (e: Exception) {
            -1 to (e.message ?: "su চলেনি")
        }
    }

    fun checkRoot(): Pair<Boolean, String> {
        val (code, out) = runSu("id", 30)
        return (code == 0 && out.contains("uid=0")) to out
    }

    private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    data class PhoneUser(val id: Int, val name: String, val flags: String)

    /** `pm list users` via root. */
    fun listUsers(): Pair<List<PhoneUser>, String> {
        val (code, out) = runSu("pm list users")
        if (code != 0) return emptyList<PhoneUser>() to out
        val users = mutableListOf<PhoneUser>()
        val re = Regex("""UserInfo\{(\d+):([^:]*):([0-9a-fA-Fx]*)\}""")
        for (m in re.findAll(out)) {
            users.add(PhoneUser(m.groupValues[1].toInt(), m.groupValues[2], m.groupValues[3]))
        }
        return users to out
    }

    /** Create a full secondary user = a real second phone space, original signatures kept. */
    fun createUser(name: String): Pair<Int, String> {
        var (code, out) = runSu("pm create-user ${q(name)}", 90)
        var id = Regex("""(?:created user id|user id)\s+(\d+)""", RegexOption.IGNORE_CASE)
            .find(out)?.groupValues?.get(1)?.toIntOrNull() ?: -1
        if (id < 0) {
            // Some builds need the explicit user type.
            val r = runSu("pm create-user --user-type android.os.usertype.full.SECONDARY ${q(name)}", 90)
            code = r.first; out = out + "\n" + r.second
            id = Regex("""(?:created user id|user id)\s+(\d+)""", RegexOption.IGNORE_CASE)
                .find(r.second)?.groupValues?.get(1)?.toIntOrNull() ?: -1
        }
        if (id >= 0) runSu("am start-user $id", 60)
        return id to out
    }

    fun startUser(id: Int): Pair<Boolean, String> {
        val (code, out) = runSu("am start-user $id", 60)
        return (code == 0) to out
    }

    fun stopUser(id: Int): Pair<Boolean, String> {
        val (code, out) = runSu("am stop-user -f $id", 60)
        return (code == 0) to out
    }

    fun removeUser(id: Int): Pair<Boolean, String> {
        val (code, out) = runSu("pm remove-user $id", 90)
        return (code == 0 && !out.contains("Error", true)) to out
    }

    fun switchUser(id: Int): Pair<Boolean, String> {
        val (code, out) = runSu("am switch-user $id", 60)
        return (code == 0) to out
    }

    /** Install an already-present app into the second user (same APK, same signature, fresh data). */
    fun installExisting(userId: Int, pkg: String): Pair<Boolean, String> {
        var (code, out) = runSu("pm install-existing --user $userId ${q(pkg)}", 120)
        if (code != 0 || out.contains("Error", true) || out.contains("Failure", true)) {
            val r = runSu("cmd package install-existing --user $userId ${q(pkg)}", 120)
            code = r.first; out = out + "\n" + r.second
        }
        val ok = out.contains("installed for user", true) || out.contains("Success", true)
        return ok to out
    }

    fun uninstallForUser(userId: Int, pkg: String): Pair<Boolean, String> {
        val (code, out) = runSu("pm uninstall --user $userId ${q(pkg)}", 90)
        return (code == 0 && out.contains("Success", true)) to out
    }

    /** Launch an app inside the second user without switching the whole phone. */
    fun launchAsUser(userId: Int, component: String): Pair<Boolean, String> {
        runSu("am start-user $userId", 60)
        val (code, out) = runSu(
            "am start --user $userId -a android.intent.action.MAIN " +
            "-c android.intent.category.LAUNCHER -n ${q(component)}", 60)
        val ok = code == 0 && !out.contains("Error", true) && !out.contains("Exception", true)
        return ok to out
    }

    fun isInstalledForUser(userId: Int, pkg: String): Boolean {
        val (code, out) = runSu("pm list packages --user $userId ${q(pkg)}", 30)
        return code == 0 && out.lines().any { it.trim() == "package:$pkg" }
    }
}
