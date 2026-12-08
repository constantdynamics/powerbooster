package nl.constantdynamics.powerbooster.tablet

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The same test values as Tep's PbLanTest (worked out with an independent implementation), so both ends agree. */
class PbLanTest {
    private val master = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8"
    private val iv = ByteArray(12) { it.toByte() }

    @Test
    fun knownValues() {
        val k = PbLan.keys(master)
        assertEquals("MqJFgyuhV13R", k.room)
        val blob = PbLan.seal(k, "req", 7, """{"sentAt":1765185000000,"acked":["a1"]}""", iv)
        assertEquals("1.AAECAwQFBgcICQoLlbYgcaW1EmN2UrAVVvsQrQ4Y2a_clfz9t5DIr1UyJD98kwuFfFN8IJhSr3rDC91aZYxxwR2aOA", blob)
        val res = "1.AAECAwQFBgcICQoLlbYyd7-oPHknSrt5G-xI8RkSy_7eh-Dz4YjboRJsJGFI3w-Wcixsz0cqDMlo72h1Qxpw2JFicZQ22ukhboUmqSX1WSvNEu-aWOeW5HalGqVRYjwNJr8EAJOLeWKdBBtiUQ"
        assertEquals("""{"actions":[{"id":"a2","type":"done","momentId":"coffee-1","date":"2026-12-08"}]}""", PbLan.open(k, "res", 7, res))
        assertEquals("tep://koppel?v=1&app=powerbooster&m=$master", PbLan.link(master))
    }

    @Test
    fun aBlobOnlyOpensForItsOwnDirectionNumberAndKey() {
        val k = PbLan.keys(master)
        val blob = PbLan.seal(k, "req", 7, "hallo")
        assertEquals("hallo", PbLan.open(k, "req", 7, blob))
        assertNull(PbLan.open(k, "res", 7, blob), "an answer is not a request")
        assertNull(PbLan.open(k, "req", 8, blob), "a recorded request cannot be sent again under a new number")
        assertNull(PbLan.open(PbLan.keys(PbLan.newMaster()), "req", 7, blob), "another key")
        assertNull(PbLan.open(k, "req", 7, blob.dropLast(2) + "AA"), "tampered")
    }

    @Test
    fun newKeysAreRandomAndValid() {
        val a = PbLan.newMaster()
        val b = PbLan.newMaster()
        assertTrue(a != b && PbLan.validMaster(a) && a.length == 43)
    }

    @Test
    fun addresses() {
        assertEquals("192.168.1.20:47474", TabletClient.normalize(" 192.168.1.20 "))
        assertEquals("192.168.1.20:8080", TabletClient.normalize("http://192.168.1.20:8080/"))
        assertEquals("tep.local:47474", TabletClient.normalize("tep.local"))
        assertNull(TabletClient.normalize("niet een adres"))
        assertNull(TabletClient.normalize(""))
    }
}
