package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.config.ClassroomConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.DeviceConfig
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.config.SchoolPublicKey
import io.github.wi_wissen.goldfish.store.ConfigStore

/**
 * With what a pupil tablet proves its name in the classroom: a certificate signed with the school's key. The school server
 * makes it, or the tablet itself once, with the key of its setup. Afterwards the tablet has only the public half.
 */
class TabletCertificate(private val config: ConfigStore) {
    class Proof(val school: SchoolPublicKey, val certificate: String)

    private fun school() = config.model(ConfigFile.CLASSROOM) as? ClassroomConfig

    private fun pupil(): DeviceConfig? = config.settings()?.device?.takeIf { it.role == DeviceRole.PUPIL }

    /** Null without one for this key, this name and the school's key of now: a new name needs a new one. */
    @Synchronized
    fun current(): Proof? {
        val device = pupil() ?: return null
        val school = school() ?: return null
        val stored = config.secret(NAME)?.decodeToString() ?: return null
        return Proof(school.publicKey, stored).takeIf { HostCertificate.isValid(stored, school.publicKey, config.deviceKey(), device.name) }
    }

    /** From the school server. False: it is not for this tablet. */
    @Synchronized
    fun keep(certificate: String): Boolean {
        val device = pupil() ?: return false
        val school = school() ?: return false
        if (!HostCertificate.isValid(certificate, school.publicKey, config.deviceKey(), device.name)) return false
        config.putSecret(NAME, certificate.toByteArray())
        return true
    }

    /** As long as a pupil tablet has the private key: signs what is missing, then forgets the key. */
    @Synchronized
    fun settle() {
        val device = pupil() ?: return
        val school = school() ?: return
        val key = school.privateKey ?: return
        if (current() == null) config.putSecret(NAME, HostCertificate.sign(key, config.deviceKey(), device.name).toByteArray())
        config.put(ConfigFile.CLASSROOM, ClassroomConfig(school.publicKey, null, school.lockedKey).toBytes())
    }

    private companion object {
        const val NAME = "host-certificate"
    }
}
