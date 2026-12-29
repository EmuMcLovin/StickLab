package com.sticklab.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Plan Regel 7: Nur auf dem bekannten Gerät mit bekannter Firmware laufen riskante Funktionen.
// Die Texte stammen vom Odin des Besitzers (gelesen 05.11.2026) und von einem Odin 3 Portal (Diagnose-Bericht 09.12.2026)
class DeviceCheckTest {

    private val knownDisplay = "Odin3_V1.0.0.187_20260616_193307_user"
    private val portalDisplay = "Odin3Portal_V1.0.0.259_20261202_175755_user"
    private val thorDisplay = "Thor_V1.0.0.377_20260206_165408_user"

    @Test
    fun odinWithMeasuredFirmwareIsKnown() {
        assertEquals(DeviceSupport.KNOWN, DeviceCheck.classify("Odin3", knownDisplay))
    }

    @Test
    fun odinWithOtherFirmwareIsNotKnown() {
        val newer = "Odin3_V1.0.0.200_20270101_000000_user"
        assertEquals(DeviceSupport.UNKNOWN_FIRMWARE, DeviceCheck.classify("Odin3", newer))
    }

    // Eine Version darf nicht durch einen ähnlichen Anfang als bekannt gelten
    @Test
    fun longerVersionWithSameStartIsNotKnown() {
        val similar = "Odin3_V1.0.0.1870_20270101_000000_user"
        assertEquals(DeviceSupport.UNKNOWN_FIRMWARE, DeviceCheck.classify("Odin3", similar))
    }

    @Test
    fun odinWithUnreadableFirmwareIsNotKnown() {
        assertEquals(DeviceSupport.UNKNOWN_FIRMWARE, DeviceCheck.classify("Odin3", "irgendetwas"))
        assertEquals(DeviceSupport.UNKNOWN_FIRMWARE, DeviceCheck.classify("Odin3", null))
        // Firmware-Text vom Portal auf einem Odin 3: passt nicht zusammen, also kein Curve mode
        assertEquals(DeviceSupport.UNKNOWN_FIRMWARE, DeviceCheck.classify("Odin3", portalDisplay))
    }

    // Am Portal läuft Curve mode auf keiner Firmware, auch nicht mit der Versionsnummer des Odin 3
    @Test
    fun portalNeverGetsCurveMode() {
        val sameNumberAsOdin3 = "Odin3Portal_V1.0.0.187_20260616_193307_user"
        for (display in listOf(portalDisplay, sameNumberAsOdin3, knownDisplay, "irgendetwas", null)) {
            assertEquals("$display", DeviceSupport.NO_CURVE_MODE, DeviceCheck.classify("Odin3 Portal", display))
        }
    }

    // Anderes Gerät bleibt unbekannt, auch wenn der Firmware-Text passen würde
    // Licht-Motor: Odin 3 mit bekannter Firmware und Portal (Diagnose 1.4, 12.12.2026), sonst nicht
    @Test
    fun lightMotorOnlyWhereProven() {
        assertTrue(DeviceSupport.KNOWN.usesLightMotor)
        assertTrue(DeviceSupport.NO_CURVE_MODE.usesLightMotor)
        assertFalse(DeviceSupport.UNKNOWN_FIRMWARE.usesLightMotor)
        assertFalse(DeviceSupport.UNKNOWN_DEVICE.usesLightMotor)
    }

    @Test
    fun thorNeverGetsCurveModeAndHasExpectedCapabilities() {
        val sameNumberAsOdin3 = "Thor_V1.0.0.187_20260616_193307_user"
        for (display in listOf(thorDisplay, sameNumberAsOdin3, knownDisplay, "irgendetwas", null)) {
            assertEquals("$display", DeviceSupport.NO_CURVE_MODE, DeviceCheck.classify("AYN Thor", display))
        }
        assertEquals("1.0.0.377", DeviceCheck.firmwareVersion(OdinModel.AYN_THOR, thorDisplay))
        assertNull(DeviceCheck.firmwareVersion(OdinModel.AYN_THOR, portalDisplay))
        assertTrue(DeviceCheck.usesLightMotor("AYN Thor", thorDisplay))
        assertFalse(DeviceCheck.usesLightMotor("Odin3", "Odin3_V1.0.0.200_20270101_000000_user"))
        assertTrue(DeviceCheck.usesLightMotor("Odin3 Portal", portalDisplay))
        assertFalse(DeviceCheck.hasBackButtons("AYN Thor"))
        assertTrue(DeviceCheck.hasBackButtons("Odin3"))
        assertTrue(DeviceCheck.hasBackButtons("Odin3 Portal"))
        assertEquals(0.05f, DeviceCheck.minStickDeadzone("AYN Thor"), 0.0001f)
        assertEquals(0.0f, DeviceCheck.minStickDeadzone("Odin3"), 0.0001f)
        assertFalse(DeviceCheck.supportsAutoSet("AYN Thor"))
        assertTrue(DeviceCheck.supportsAutoSet("Odin3"))
    }

    @Test
    fun otherDeviceIsUnknown() {
        for (model in listOf("Odin2 Portal", "Odin3 Portal Pro", "odin3 portal", "Odin3Portal", "AYN Thor Lite", "Thor", "ayn thor", "AYN_Thor", "", null)) {
            assertEquals("$model", DeviceSupport.UNKNOWN_DEVICE, DeviceCheck.classify(model, knownDisplay))
        }
    }

    @Test
    fun readsVersionFromFirmwareText() {
        assertEquals("1.0.0.187", DeviceCheck.firmwareVersion(OdinModel.ODIN_3, knownDisplay))
        assertEquals("1.0.0.259", DeviceCheck.firmwareVersion(OdinModel.ODIN_3_PORTAL, portalDisplay))
        assertNull(DeviceCheck.firmwareVersion(OdinModel.ODIN_3, portalDisplay))
        assertNull(DeviceCheck.firmwareVersion(OdinModel.ODIN_3, "irgendetwas"))
        assertNull(DeviceCheck.firmwareVersion(OdinModel.ODIN_3, null))
    }

    // Schwarze Liste (37/38) und alles rund um die Kalibrierung: am Portal nie schicken, Nummern dort nicht bewiesen
    @Test
    fun callNumbersDependOnTheDevice() {
        val values = setOf(9, 10, 12, 13, 14, 15)
        val blackList = setOf(37, 38)
        assertEquals(values + blackList, OdinMapping.allowedCalls(DeviceSupport.KNOWN))
        assertEquals(values + blackList, OdinMapping.allowedCalls(DeviceSupport.UNKNOWN_FIRMWARE))
        assertEquals(values, OdinMapping.allowedCalls(DeviceSupport.NO_CURVE_MODE))
        assertEquals(emptySet<Int>(), OdinMapping.allowedCalls(DeviceSupport.UNKNOWN_DEVICE))
    }
}
