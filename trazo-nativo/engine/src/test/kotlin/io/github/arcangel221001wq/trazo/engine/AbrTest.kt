package io.github.arcangel221001wq.trazo.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.ByteBuffer
import java.util.Base64
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pinceles de Photoshop (.abr): el lector comparado con otro independiente (ag-psd: los archivos de prueba y lo que ese
 * lector saca de ellos los escribe src/test/abr-fixtures/make.js), archivos rotos, la conversión a Trazo y pintar con
 * las puntas y texturas importadas.
 */
class AbrTest {
    private val gl = TestGL.gl

    private fun bytes(name: String) = AbrTest::class.java.getResourceAsStream("/abr/$name")!!.use { it.readBytes() }

    private fun expected(name: String) = Json(String(bytes(name.removeSuffix(".abr") + ".json"), Charsets.UTF_8)).value().obj()

    @Suppress("UNCHECKED_CAST") private fun Any?.obj() = this as Map<String, Any?>
    @Suppress("UNCHECKED_CAST") private fun Any?.arr() = this as List<Any?>
    private fun Any?.f() = (this as Number).toFloat()

    private fun near(msg: String, exp: Any?, got: Float, tol: Float = 1e-3f) =
        assertTrue("$msg: esperaba $exp, salió $got", abs(exp.f() - got) <= tol)

    private val controls = listOf("off", "fade", "pen pressure", "pen tilt", "stylus wheel", "initial direction", "direction",
        "initial rotation", "rotation")
    private val bristleShapes = listOf("round point", "round blunt", "round curve", "round angle", "round fan", "flat point",
        "flat blunt", "flat curve", "flat angle", "flat fan")
    private val erodibleShapes = listOf("erodible point", "erodible flat", "erodible round", "erodible square", "erodible triangle", "custom")
    private val blendNames = mapOf("Mltp" to "multiply", "Sbtr" to "subtraction")
    private val toolNames = mapOf("brush" to "brush", "smudge" to "smudge brush", "mixer" to "mixer brush")

    private fun dyn(msg: String, exp: Any?, got: Abr.Dyn?) {
        val e = exp.obj()
        assertNotNull(msg, got)
        assertEquals("$msg: control", controls.indexOf(e["control"]), got!!.control)
        assertEquals("$msg: pasos", (e["steps"] as Number).toInt(), got.steps)
        near("$msg: variación", e["jitter"], got.jitter)
        near("$msg: mínimo", e["minimum"], got.min)
    }

    /** Un pincel leído por Trazo [p] contra lo que leyó el otro lector [b]. */
    private fun check(at: String, p: Abr.Preset, b: Map<String, Any?>) {
        assertEquals("$at: nombre", b["name"], p.name)
        val sh = b["shape"].obj()
        val kind = when (sh["type"]) {
            "computed" -> Abr.TipKind.ROUND; "sampled" -> Abr.TipKind.SAMPLED
            "dynamic" -> Abr.TipKind.BRISTLE; "tips" -> Abr.TipKind.ERODIBLE
            else -> null
        }
        assertEquals("$at: punta", kind, p.tip.kind)
        near("$at: tamaño", sh["size"], p.tip.size)
        near("$at: ángulo", sh["angle"], p.tip.angle)
        sh["roundness"]?.let { near("$at: redondez", it, p.tip.roundness) }
        // sin la clave, cada lector pone lo suyo por omisión
        if ("spacingOn" in sh) {
            assertEquals("$at: con separación", sh["spacingOn"], p.tip.spacingOn)
            near("$at: separación", sh["spacing"], p.tip.spacing)
        }
        sh["flipX"]?.let { assertEquals("$at: volteo x", it, p.tip.flipX) }
        sh["flipY"]?.let { assertEquals("$at: volteo y", it, p.tip.flipY) }
        when (kind) {
            Abr.TipKind.ROUND -> near("$at: dureza", sh["hardness"], p.tip.hardness)
            Abr.TipKind.SAMPLED -> assertEquals("$at: imagen", sh["sampledData"], p.tip.sample)
            Abr.TipKind.BRISTLE -> assertEquals("$at: forma", sh["shape"], bristleShapes[p.tip.shape])
            Abr.TipKind.ERODIBLE -> {
                assertEquals("$at: forma", sh["tipsType"], erodibleShapes[p.tip.shape])
                near("$at: dureza", sh["tipsHardness"], p.tip.hardness)
            }
            null -> fail("$at: tipo ${sh["type"]}")
        }
        val sd = b["shapeDynamics"]?.obj()
        if (sd == null) assertNull("$at: sin forma dinámica", p.size)
        else {
            dyn("$at: tamaño", sd["sizeDynamics"], p.size)
            near("$at: diámetro mínimo", sd["minimumDiameter"], p.minDiameter)
            dyn("$at: giro", sd["angleDynamics"], p.angle)
            dyn("$at: redondez", sd["roundnessDynamics"], p.roundness)
            near("$at: redondez mínima", sd["minimumRoundness"], p.minRoundness)
            assertEquals("$at: volteo x al azar", sd["flipX"], p.flipXJitter)
            assertEquals("$at: volteo y al azar", sd["flipY"], p.flipYJitter)
        }
        val sc = b["scatter"]?.obj()
        if (sc == null) { assertNull("$at: sin dispersión", p.scatter); assertEquals("$at: cantidad", 1, p.count) }
        else {
            dyn("$at: dispersión", sc["scatterDynamics"], p.scatter)
            assertEquals("$at: cantidad", (sc["count"] as Number).toInt(), p.count)
            near("$at: variación de la cantidad", sc["countDynamics"].obj()["jitter"], p.countJitter)
            assertEquals("$at: en los dos ejes", sc["bothAxes"], p.bothAxes)
        }
        val tx = b["texture"]?.obj()
        if (tx == null) assertNull("$at: sin textura", p.texture)
        else {
            val t = p.texture!!
            assertEquals("$at: patrón", tx["id"], t.id)
            assertEquals("$at: nombre del patrón", tx["name"], t.name)
            near("$at: escala", tx["scale"], t.scale)
            near("$at: profundidad", tx["depth"], t.depth)
            assertEquals("$at: invertir", tx["invert"], t.invert)
            near("$at: brillo", tx["brightness"], t.brightness)
            near("$at: contraste", tx["contrast"], t.contrast)
            assertEquals("$at: modo", tx["blendMode"], blendNames[t.mode])
            assertEquals("$at: en cada estampa", tx["textureEachTip"], t.eachTip)
        }
        val tr = b["transfer"]?.obj()
        if (tr == null) { assertNull("$at: sin transferencia", p.flow); assertNull(p.opacity) }
        else {
            dyn("$at: flujo", tr["flowDynamics"], p.flow)
            dyn("$at: opacidad", tr["opacityDynamics"], p.opacity)
        }
        assertEquals("$at: pincel doble", "dualBrush" in b, p.dual)
        assertEquals("$at: color dinámico", "colorDynamics" in b, p.colorDynamics)
        assertEquals("$at: bordes húmedos", b["wetEdges"], p.wetEdges)
        assertEquals("$at: ruido", b["noise"], p.noise)
        assertEquals("$at: aerógrafo", b["buildUp"], p.buildUp)
        val to = b["toolOptions"]?.obj()
        if (to == null) assertNull("$at: sin opciones de herramienta", p.tool)
        else {
            val t = p.tool!!
            assertEquals("$at: herramienta", to["type"], toolNames[t.kind])
            near("$at: opacidad", to["opacity"].f() / 100f, t.opacity)
            near("$at: flujo", to["flow"].f() / 100f, t.flow)
            if (to["smoothing"] == true) near("$at: estabilización", to["smoothingValue"], t.smoothing!!) else assertNull(t.smoothing)
            assertEquals("$at: presión → tamaño", to["usePressureOverridesSize"], t.pressureSize)
            assertEquals("$at: presión → opacidad", to["usePressureOverridesOpacity"], t.pressureOpacity)
        }
        assertEquals("$at: carpetas", b["group"]?.arr() ?: emptyList<String>(), p.groups)
    }

    @Test fun leeIgualQueOtroLector() {
        for (name in listOf("v1.abr", "v2.abr", "v6-1.abr", "v6-2.abr", "v10.abr")) {
            val f = Abr.read(bytes(name))
            val exp = expected(name)
            // un pincel cuya punta no está en el archivo no se puede usar: Trazo lo salta (y lo cuenta)
            val all = exp["brushes"].arr().map { it.obj() }
            val usable = all.filter { b -> (b["shape"].obj()["sampledData"] as String?)?.let { it in f.samples } ?: true }
            assertEquals("$name: pinceles", usable.size, f.presets.size)
            for ((p, b) in f.presets.zip(usable)) check("$name «${b["name"]}»", p, b)
            // las puntas, byte a byte
            val samples = exp["samples"].arr().map { it.obj() }
            assertEquals("$name: puntas", samples.size, f.samples.size)
            for (s in samples) {
                val mine = f.samples[s["id"]] ?: error("$name: falta la punta ${s["id"]}")
                assertEquals(s["w"].f().toInt(), mine.w); assertEquals(s["h"].f().toInt(), mine.h)
                val a = mine.alpha()
                assertEquals(mine.w, a.w); assertEquals(mine.h, a.h)
                assertArrayEquals("$name: alfa de ${s["id"]}", Base64.getDecoder().decode(s["alpha"] as String), a.px)
            }
            // los patrones: lo claro de cada píxel (±1 por redondeo)
            val patterns = exp["patterns"].arr().map { it.obj() }
            assertEquals("$name: patrones", patterns.size, f.patterns.size)
            for (pt in patterns) {
                val mine = f.patterns[pt["id"]] ?: error("$name: falta el patrón ${pt["id"]}")
                assertEquals(pt["name"], mine.name)
                assertEquals(pt["w"].f().toInt(), mine.w); assertEquals(pt["h"].f().toInt(), mine.h)
                val g = mine.gray()
                val ref = Base64.getDecoder().decode(pt["lum"] as String)
                assertEquals(ref.size, g.px.size)
                for (i in ref.indices) {
                    val d = abs((ref[i].toInt() and 255) - (g.px[i].toInt() and 255))
                    if (d > 1) fail("$name: patrón «${mine.name}», píxel $i: ${ref[i].toInt() and 255} y ${g.px[i].toInt() and 255}")
                }
            }
        }
        assertEquals("v1: el de tipo desconocido se salta", 1, Abr.read(bytes("v1.abr")).skipped)
        assertEquals("v6-2: el que no tiene punta se salta", 1, Abr.read(bytes("v6-2.abr")).skipped)
        val v62 = Abr.read(bytes("v6-2.abr"))
        assertEquals(6, v62.version)
        assertEquals(listOf("Tintas"), v62.presets[0].groups)
    }

    @Test fun sinAjustesOCortadoUsaLasPuntas() {
        // sin la sección de ajustes, cada punta es un pincel con lo de Photoshop por omisión
        val f = Abr.read(bytes("sin-ajustes.abr"))
        assertEquals(2, f.presets.size)
        assertTrue(f.presets.all { it.tip.kind == Abr.TipKind.SAMPLED && it.tip.spacing == .25f && it.tip.sample in f.samples })
        val r = AbrConvert.convert(f, "sin-ajustes.abr")
        assertEquals(listOf("Pincel 1", "Pincel 2"), r.brushes.map { it.name })
        // cortado a la mitad de los ajustes: lo mismo con las puntas que llegaron
        val c = Abr.read(bytes("cortado.abr"))
        assertEquals(2, c.samples.size)
        assertEquals(2, c.presets.size)
        assertEquals(2, AbrConvert.convert(c, "cortado.abr").brushes.size)
    }

    /** Lo que se lee de un archivo, para comparar dos lecturas. */
    private fun Abr.File.summary(): List<Any?> = listOf(
        presets.map { listOf(it.name, it.tip.kind, it.tip.sample, it.tip.size, it.tip.angle, it.groups, it.texture?.id) },
        samples.values.map { listOf(it.id, it.w, it.h, it.alpha(64).px.contentHashCode()) },
        patterns.values.map { listOf(it.id, it.name, it.w, it.h, it.gray(64).px.contentHashCode()) },
        skipped,
    )

    @Test fun variantesRarasDelFormato() {
        for (name in listOf("v6-1.abr", "v6-2.abr", "v10.abr")) {
            val o = bytes(name)
            val want = Abr.read(o).summary()
            // otra versión u otra subversión con las mismas secciones (la 6.1 guarda sus puntas de otra forma que la 6.2)
            for ((at, v) in listOf(0 to 8, 0 to 11, 2 to 3, 2 to 7)) {
                val b = o.copyOf(); b[at] = 0; b[at + 1] = v.toByte()
                assertTrue("$name: se reconoce con ${if (at == 0) "versión" else "subversión"} $v", Abr.looksLike(b))
                assertEquals("$name con ${if (at == 0) "versión" else "subversión"} $v", want, Abr.read(b).summary())
            }
            // una sección desconocida de largo impar, sin relleno: todo lo que sigue queda desalineado
            val extra = byteArrayOf(*"8BIMzzzz".toByteArray(), 0, 0, 0, 5, 1, 2, 3, 4, 5)
            val shifted = o.copyOfRange(0, 4) + extra + o.copyOfRange(4, o.size)
            assertEquals("$name corrido", want, Abr.read(shifted).summary())
        }
        // lo que no es un .abr sigue sin serlo
        for (junk in listOf("PK\u0003\u0004abcd", "Rar!\u001a\u0007\u0000x", "8BPS\u0000\u0001xxxx", "{\"app\":\"trazo\"}"))
            assertTrue(junk, !Abr.looksLike(junk.toByteArray(Charsets.ISO_8859_1)))
        assertTrue(!Abr.looksLike(byteArrayOf(0, 6, 0, 2, 'x'.code.toByte(), 'B'.code.toByte(), 'I'.code.toByte(), 'M'.code.toByte())))
    }

    @Test fun archivosRotosNoRompenNada() {
        val rnd = Random(7)
        var ok = 0; var bad = 0
        fun tryRead(b: ByteArray) {
            val f = try { Abr.read(b) } catch (x: Abr.Bad) { bad++; return }
            ok++
            for (s in f.samples.values) s.alpha(96)
            for (p in f.patterns.values) p.gray(96)
            AbrConvert.convert(f, "roto.abr")
        }
        for (name in listOf("v1.abr", "v2.abr", "v6-1.abr", "v6-2.abr", "v10.abr", "sin-ajustes.abr")) {
            val b = bytes(name)
            // cortado en muchos lugares
            val step = maxOf(1, b.size / 160)
            var n = 0
            while (n < b.size) { tryRead(b.copyOf(n)); n += step }
            // bytes cambiados al azar
            repeat(150) {
                val c = b.copyOf()
                repeat(1 + rnd.nextInt(8)) { c[rnd.nextInt(c.size)] = rnd.nextInt(256).toByte() }
                tryRead(c)
            }
        }
        assertTrue("se leyeron algunos ($ok) y otros no ($bad)", ok > 100 && bad > 100)
        // lo que no es un .abr
        for (junk in listOf(ByteArray(0), ByteArray(3), "\u0089PNG\r\n\u001a\n".toByteArray(Charsets.ISO_8859_1), ByteArray(64) { it.toByte() },
                "PK\u0003\u0004xxxxxxxx".toByteArray(Charsets.ISO_8859_1), ByteArray(40) { if (it == 1) 6 else 0 })) {
            try { Abr.read(junk); fail("no es un .abr: ${junk.size} bytes") } catch (x: Abr.Bad) { }
        }
    }

    @Test fun conviertePhotoshopATrazo() {
        val r = AbrConvert.convert(Abr.read(bytes("v6-1.abr")), "/descargas/Mis_pinceles.abr")
        assertEquals(3, r.brushes.size); assertEquals(0, r.skipped)
        assertTrue("sin carpetas: el nombre del archivo", r.brushes.all { it.group == "Mis pinceles" })
        val (tinta, dura, tri) = r.brushes

        assertEquals("Tinta seca ñ", tinta.name); assertEquals(BrushKind.PAINT, tinta.kind)
        with(tinta.settings) {
            assertEquals(45f, size, 1e-3f); assertEquals(-30f, angle, 1e-3f); assertEquals(.8f, roundness, 1e-3f)
            assertEquals(.15f, spacing, 1e-3f)
            assertTrue(pressureSize); assertEquals(.2f, minSize, 1e-3f); assertEquals(.1f, sizeJitter, 1e-3f)
            assertTrue("sigue la dirección", follow); assertEquals(.25f, rotJitter, 1e-3f)
            assertEquals("120 % de Photoshop", .8f, scatter, 1e-3f); assertEquals(3, count)
            assertTrue("presión → flujo", pressureOpacity); assertEquals(.3f, jitter, 1e-3f)
            assertEquals("resta: grano fuerte", .7f * .85f, grain, 1e-3f); assertEquals(.5f, grainScale, 1e-3f)
        }
        assertTrue(tinta.approx.isEmpty())
        // la «L» volteada: su barra queda a la derecha
        val lTip = tinta.tip!!
        assertEquals(256, lTip.w); assertEquals(256, lTip.h)
        fun avg(g: Abr.Gray, x0: Int, x1: Int, y0: Int, y1: Int): Float {
            var s = 0L; for (y in y0 until y1) for (x in x0 until x1) s += g.px[y * g.w + x].toInt() and 255
            return s.toFloat() / ((x1 - x0) * (y1 - y0))
        }
        assertTrue("barra a la derecha", avg(lTip, 215, 250, 60, 190) > 200f)
        assertTrue("nada a la izquierda", avg(lTip, 5, 40, 60, 150) < 60f)
        assertTrue("barra abajo", avg(lTip, 20, 236, 175, 200) > 200f)
        assertTrue("arriba y abajo de la imagen, vacío", avg(lTip, 0, 256, 0, 45) == 0f && avg(lTip, 0, 256, 212, 256) == 0f)
        // la textura: 64 × 48, invertida (lo claro del patrón ahora frena la tinta)
        val g = tinta.grain!!
        assertEquals(64, g.w); assertEquals(48, g.h)
        val light = g.px[0 * 64 + 1].toInt() and 255   // patrón 200
        val dark = g.px[0 * 64 + 5].toInt() and 255    // patrón 60
        assertTrue("invertida: $light < $dark", light < dark)

        assertEquals("Redonda dura", dura.name)
        assertNull(dura.tip); assertNull(dura.grain)
        with(dura.settings) {
            assertEquals("", tip); assertEquals(1f, hardness, 1e-3f); assertEquals(45f, angle, 1e-3f); assertEquals(.5f, roundness, 1e-3f)
            assertEquals(.8f, opacity, 1e-3f)
            // flujo 40 % por estampa con separación 25 %: lo mismo en la redonda de Trazo
            assertEquals(1f - .6f * .6f * .6f * .6f, flow, 1e-3f)
            assertEquals(35f, smoothing, 1e-3f)
            assertTrue(pressureOpacity); assertTrue(!pressureSize)
        }

        assertEquals("Triángulo", tri.name)
        with(tri.settings) {
            assertEquals("hasta 500 px", 500f, size, 1e-3f)
            assertEquals("sin separación: la de siempre", .25f, spacing, 1e-3f)
            assertEquals("desvanecer: se afila al final", 1f, taperOut, 1e-3f)
            assertEquals("multiplicar: grano suave", .4f * .6f, grain, 1e-3f); assertEquals(2f, grainScale, 1e-3f)
        }
        assertEquals(setOf("tamaño", "desvanecer", "bordes húmedos", "ruido"), tri.approx)
        // volteado de arriba abajo: el triángulo queda con la punta abajo
        val t = tri.tip!!
        fun width(y: Int) = (0 until t.w).count { (t.px[y * t.w + it].toInt() and 255) > 128 }
        assertTrue("ancho arriba (${width(30)}) y angosto abajo (${width(220)})", width(30) > width(220) * 3)
        assertEquals(32, tri.grain!!.w)
    }

    @Test fun carpetasYLoQueSeAproxima() {
        val r = AbrConvert.convert(Abr.read(bytes("v6-2.abr")), "v6-2.abr")
        assertEquals(listOf("Mancha", "Cerdas", "Gastada", "L de nuevo"), r.brushes.map { it.name })
        assertEquals("la carpeta de adentro; sin carpeta, el archivo", listOf("Tintas", "Tintas", "Viejas", "v6-2"), r.brushes.map { it.group })
        assertEquals("el que no tiene punta", 1, r.skipped)
        val (mancha, cerdas, gastada, l) = r.brushes
        assertEquals("punta grande: 512", 512, mancha.tip!!.w)
        assertTrue(mancha.settings.pressureSize); assertEquals(.3f, mancha.settings.minSize, 1e-3f)
        assertEquals(setOf("inclinación", "redondez variable", "pincel doble", "color dinámico"), mancha.approx)
        assertEquals("cerdas", cerdas.settings.tip); assertTrue(cerdas.settings.follow); assertEquals(.02f, cerdas.settings.spacing, 1e-4f)
        assertEquals("sq", gastada.settings.tip); assertEquals(.6f, gastada.settings.hardness, 1e-3f); assertEquals(-10f, gastada.settings.angle, 1e-3f)
        assertTrue("punta que se gasta" in gastada.approx)
        assertEquals(256, l.tip!!.w)

        val v10 = AbrConvert.convert(Abr.read(bytes("v10.abr")), "v10.abr").brushes
        assertEquals(listOf("Difumino", "Mezclador", "Pocas claves"), v10.map { it.name })
        assertEquals(BrushKind.SMUDGE, v10[0].kind)
        assertEquals(BrushKind.PAINT, v10[1].kind); assertTrue("mezclador" in v10[1].approx)
        with(v10[2].settings) { assertEquals(12f, size, 1e-3f); assertEquals(1f, hardness, 1e-3f); assertEquals(.25f, spacing, 1e-3f) }

        // versiones viejas: los nombres en UTF-16 y la punta compartida entre pinceles iguales
        val v2 = AbrConvert.convert(Abr.read(bytes("v2.abr")), "Viejos.abr").brushes
        assertEquals(listOf("Ñandú ✓ 1", "Gris 16"), v2.map { it.name })
        assertTrue(v2.all { it.group == "Viejos" })
        val v1 = AbrConvert.convert(Abr.read(bytes("v1.abr")), "uno.abr").brushes
        assertEquals(2, v1.size)
        with(v1[0].settings) { assertEquals(19f, size, 1e-3f); assertEquals(-30f, angle, 1e-3f); assertEquals(.8f, hardness, 1e-3f) }
        // dos pinceles con la misma punta y el mismo volteo comparten la imagen
        val twice = Abr.read(bytes("sin-ajustes.abr")).let { f -> Abr.File(f.version, f.presets + f.presets, f.samples, f.patterns, 0) }
        val tw = AbrConvert.convert(twice, "x.abr").brushes
        assertEquals(4, tw.size); assertSame(tw[0].tip, tw[2].tip)
        assertEquals("nombres sin repetir", 4, tw.map { it.name }.toSet().size)
        // de a uno (como importa la app): cada imagen viaja una sola vez; los que la repiten traen solo su clave
        val sent = ArrayList<AbrBrush>()
        assertEquals(0, AbrConvert.stream(twice, "x.abr") { sent += it })
        assertEquals(4, sent.size)
        assertNotNull(sent[0].tip); assertNull(sent[2].tip); assertEquals(sent[0].tipId, sent[2].tipId)
        assertTrue(Abr.looksLike(bytes("v6-2.abr")) && Abr.looksLike(bytes("v2.abr")) && Abr.looksLike(bytes("v1.abr")))
        assertTrue(!Abr.looksLike("PK\u0003\u0004xxxx".toByteArray()) && !Abr.looksLike(ByteArray(8)) && !Abr.looksLike(ByteArray(3)))
    }

    // ---------- pintar ----------

    private fun engine(w: Int, h: Int): Engine {
        val e = Engine(gl)
        e.newDoc(w, h)
        e.view.s = 1f; e.view.r = 0f; e.view.x = 0f; e.view.y = 0f; e.view.f = 1f
        e.color = 0x000000
        return e
    }

    private fun solid(size: Float) = BrushSettings(size, 1f, 1f, 1f, 0f, false, false, 1f, .05f)

    private fun ink(b: ByteBuffer, w: Int, x: Int, y: Int) = 255 - (b.get((y * w + x) * 4).toInt() and 255)

    private fun avgInk(b: ByteBuffer, w: Int, x0: Int, x1: Int, y0: Int, y1: Int): Float {
        var s = 0L; for (y in y0 until y1) for (x in x0 until x1) s += ink(b, w, x, y)
        return s.toFloat() / ((x1 - x0) * (y1 - y0))
    }

    private fun line(e: Engine, x0: Float, y0: Float, x1: Float, y1: Float, n: Int = 80) {
        var t = 1000L
        e.strokeBegin(x0, y0, 1f, t)
        for (i in 1..n) { t += 8; val u = i / n.toFloat(); e.strokeMove(x0 + (x1 - x0) * u, y0 + (y1 - y0) * u, 1f, t) }
        e.strokeEnd(); e.flushComposite()
    }

    @Test fun pintaConLaPuntaDePhotoshop() {
        val tip = AbrConvert.convert(Abr.read(bytes("v6-1.abr")), "x.abr").brushes[0].tip!!
        val e = engine(300, 300)
        e.setTipImage("img:L", tip.w, tip.px)
        Brushes.setCustom(listOf(BrushDef("c_L", "L", BrushKind.PAINT, solid(200f).copy(tip = "img:L"))))
        try {
            e.tool = "c_L"
            assertTrue(e.strokeBegin(150f, 150f, 1f, 1000L)); e.strokeEnd(); e.flushComposite()
            val c = e.readComposite(true)
            TestGL.savePng("abr-punta", 300, 300, c, flip = false)
            // la estampa (200 px) va de 50 a 250: la «L» volteada, con la barra a la derecha y la otra abajo
            assertTrue("barra a la derecha", avgInk(c, 300, 222, 242, 100, 175) > 200f)
            assertTrue("barra abajo", avgInk(c, 300, 60, 240, 185, 205) > 200f)
            assertTrue("izquierda casi vacía", avgInk(c, 300, 55, 80, 100, 170) < 70f)
            assertTrue("arriba de la imagen, vacío", avgInk(c, 300, 50, 250, 55, 85) < 5f)
        } finally {
            Brushes.setCustom(emptyList())
        }
    }

    /** Rayas de [n] px: la mitad izquierda de cada cuadro frena la tinta y la derecha la deja pasar. */
    private fun stripes(n: Int) = Abr.Gray(n, n, ByteArray(n * n) { i -> if (i % n < n / 2) 0 else 255.toByte() })

    private fun checkStripes(c: ByteBuffer, w: Int, period: Int, y: Int, msg: String) {
        var x0 = 0
        while (x0 + period <= w) {
            assertTrue("$msg: sin tinta en ${x0 + period / 4}", ink(c, w, x0 + period / 4, y) < 40)
            assertTrue("$msg: tinta en ${x0 + period * 3 / 4}", ink(c, w, x0 + period * 3 / 4, y) > 200)
            x0 += period
        }
    }

    @Test fun granoPropioDeLaTextura() {
        val e = engine(256, 64)
        e.setGrainImage("img:rayas", stripes(32))
        e.tool = "pincel"
        // la imagen mide 32 px y la escala es 2: se repite cada 64 px del dibujo
        e.brushes["pincel"] = solid(40f).copy(grain = 1f, grainScale = 2f, grainImg = "img:rayas")
        line(e, 0f, 32f, 256f, 32f)
        val c = e.readComposite(true)
        TestGL.savePng("abr-grano", 256, 64, c, flip = false)
        checkStripes(c, 256, 64, 32, "grano propio")
        // un grano que no está: el del papel (la tinta pasa en las dos mitades, salvo el poro del papel)
        val e2 = engine(256, 64)
        e2.tool = "pincel"
        e2.brushes["pincel"] = solid(40f).copy(grain = .3f, grainImg = "img:noesta")
        line(e2, 0f, 32f, 256f, 32f)
        val c2 = e2.readComposite(true)
        assertTrue("con el papel, tinta a la izquierda", avgInk(c2, 256, 8, 24, 25, 40) > 120f)
        assertTrue("y a la derecha", avgInk(c2, 256, 40, 56, 25, 40) > 120f)
    }

    @Test fun puntasYGranosSeCarganCuandoHacenFalta() {
        val e = engine(256, 200)
        val asked = ArrayList<String>()
        val half = 64
        e.tipSource = { k ->
            asked += k
            val n = k.removePrefix("img:p").toIntOrNull()
            // media punta: sólo la mitad izquierda tiene tinta
            if (n == null) null else half to ByteArray(half * half) { i -> if (i % half < half / 2) 255.toByte() else 0 }
        }
        e.grainSource = { k -> if (k == "img:rayas") stripes(32) else null }
        e.tool = "pincel"
        e.brushes["pincel"] = solid(40f).copy(grain = 1f, grainScale = 2f, grainImg = "img:rayas")
        line(e, 0f, 40f, 256f, 40f)
        checkStripes(e.readComposite(true), 256, 64, 40, "grano leído al pintar")
        // más puntas de las que se guardan: se sueltan las viejas y se vuelven a leer
        for (i in 0 until 70) {
            e.brushes["pincel"] = solid(60f).copy(tip = "img:p$i")
            assertTrue(e.strokeBegin(128f, 140f, 1f, 1000L + i)); e.strokeEnd()
        }
        e.flushComposite()
        val c = e.readComposite(true)
        assertTrue("media punta: izquierda con tinta", ink(c, 256, 110, 140) > 200)
        assertTrue("derecha sin tinta", ink(c, 256, 146, 140) < 30)
        assertEquals(70, asked.count { it.startsWith("img:p") })
        e.brushes["pincel"] = solid(60f).copy(tip = "img:p0")
        e.strokeBegin(128f, 140f, 1f, 2000L); e.strokeEnd()
        assertEquals("la primera ya se había soltado", 71, asked.count { it.startsWith("img:p") })
        // una punta que no está se pinta redonda
        e.brushes["pincel"] = solid(30f).copy(tip = "img:noesta")
        assertTrue(e.strokeBegin(40f, 140f, 1f, 3000L)); e.strokeEnd(); e.flushComposite()
        assertTrue(ink(e.readComposite(true), 256, 40, 140) > 200)
    }

    @Test fun todosLosPincelesImportadosPintan() {
        val brushes = listOf("v2.abr", "v6-1.abr", "v6-2.abr", "v10.abr").flatMap { AbrConvert.convert(Abr.read(bytes(it)), it).brushes }
        val rowH = 64; val w = 560; val h = rowH * brushes.size
        val e = engine(w, h)
        val defs = ArrayList<BrushDef>()
        brushes.forEachIndexed { i, b ->
            val s = b.settings.copy(size = minOf(b.settings.size, 44f), smoothing = 0f)
            b.tip?.let { e.setTipImage("img:t$i", it.w, it.px); s.tip = "img:t$i" }
            b.grain?.let { e.setGrainImage("img:g$i", it); s.grainImg = "img:g$i" }
            defs += BrushDef("c_$i", b.name, b.kind, s)
        }
        Brushes.setCustom(defs)
        try {
            brushes.forEachIndexed { i, _ ->
                e.tool = "c_$i"
                val y = i * rowH + rowH / 2f
                var t = 1000L
                assertTrue(e.strokeBegin(24f, y, .3f, t))
                for (k in 1..120) {
                    t += 8
                    val u = k / 120f
                    e.strokeMove(24f + u * 510f, y + 12f * sin(u * 12f), .3f + .7f * sin(u * PI).toFloat(), t)
                }
                e.strokeEnd(); e.flushComposite()
            }
            val c = e.readComposite(true)
            TestGL.savePng("abr-pinceles", w, h, c, flip = false)
            brushes.forEachIndexed { i, b ->
                if (b.kind == BrushKind.SMUDGE) return@forEachIndexed
                val a = avgInk(c, w, 0, w, i * rowH, (i + 1) * rowH)
                assertTrue("«${b.name}» pinta: $a", a > 1f)
            }
        } finally {
            Brushes.setCustom(emptyList())
        }
    }
}

/** Lo justo de JSON para leer lo que escribe make.js. */
private class Json(private val s: String) {
    private var i = 0

    private fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }

    private fun expect(c: Char) { ws(); check(i < s.length && s[i] == c) { "JSON: esperaba «$c» en $i" }; i++ }

    fun value(): Any? {
        ws()
        return when (s[i]) {
            '{' -> {
                i++
                val m = LinkedHashMap<String, Any?>()
                ws()
                if (s[i] == '}') { i++; return m }
                while (true) {
                    ws(); val k = str(); expect(':'); m[k] = value(); ws()
                    if (s[i] == ',') { i++; continue }
                    expect('}'); break
                }
                m
            }
            '[' -> {
                i++
                val l = ArrayList<Any?>()
                ws()
                if (s[i] == ']') { i++; return l }
                while (true) {
                    l += value(); ws()
                    if (s[i] == ',') { i++; continue }
                    expect(']'); break
                }
                l
            }
            '"' -> str()
            't' -> { i += 4; true }
            'f' -> { i += 5; false }
            'n' -> { i += 4; null }
            else -> {
                val st = i
                while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
                s.substring(st, i).toDouble()
            }
        }
    }

    private fun str(): String {
        expect('"')
        val b = StringBuilder()
        while (true) {
            when (val c = s[i++]) {
                '"' -> return b.toString()
                '\\' -> when (val e = s[i++]) {
                    'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r'); 'b' -> b.append('\b'); 'f' -> b.append('\u000c')
                    'u' -> { b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                    else -> b.append(e)
                }
                else -> b.append(c)
            }
        }
    }
}
