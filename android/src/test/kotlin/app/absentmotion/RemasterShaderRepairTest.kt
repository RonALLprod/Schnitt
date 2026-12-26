package app.absentmotion

import app.absentmotion.effects.repairShader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemasterShaderRepairTest {
    @Test fun missingHostValuesAreDeclaredAfterTheVersion() {
        val out = repairShader("#version 300\nfloat f() { return acGiroPorQuadroDoAm; }")
        assertTrue(out.startsWith("#version 300\nconst float acGiroPorQuadroDoAm = 0.0;\n"))
    }

    @Test fun aRepeatedHelperIsKeptOnce() {
        val helper = "float g(float a) { return a; }\n"
        assertEquals(1, Regex("float g").findAll(repairShader(helper + helper)).count())
    }

    @Test fun aGoodShaderIsLeftAlone() {
        val good = "#version 300\nhalf4 main(float2 p) { return half4(1.0); }"
        assertEquals(good, repairShader(good))
    }
}
