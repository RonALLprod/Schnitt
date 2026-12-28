package app.absentmotion.effects

/** Values the original host computed for a few effects. Neutral ones let the effect compile and run. */
private val HostValues = mapOf(
    "acGiroPorQuadroDoAm" to "const float acGiroPorQuadroDoAm = 0.0;",
    "acEscalaPorQuadroDoAm" to "const float acEscalaPorQuadroDoAm = 0.0;",
    "acProporcaoDoNode" to "const float2 acProporcaoDoNode = float2(1.0);",
    "acCamera3D" to "const int acCamera3D = 0;",
    "acCamadaPropria" to "const int acCamadaPropria = 0;",
    "acAmostras" to "const int acAmostras = 4;",
    "acVelocidadeDoAm" to "const float2 acVelocidadeDoAm = float2(0.0);",
    "acPivoDoAm" to "const float2 acPivoDoAm = float2(0.0);",
    "acIterationCount" to "const int acIterationCount = 1;",
    "acIteration" to "const int acIteration = 0;",
)

private val Function = Regex("""(?m)^[ \t]*(?:void|float|int|bool|uint|[iub]?vec[234]|float[234](?:x[234])?|half[234]?|int[234]|uint[234]|mat[234])[ \t]+(\w+)[ \t]*\(([^()]*)\)\s*\{""")
private val WholeScreenSize = Regex("""\bgetTexSize\s*\(\s*screen\.zw\s*\)""")
private val GuidesAsBool = Regex("""\bif\s*\(\s*acShowGuides\s*\)""")
private val ScalarHelper = Regex("""(?m)^[ \t]*int (amClampI|amMaxI|amMinI)\(int [^\n]*$""")
private val FloatIndex = Regex("""\[\s*clamp\(\s*(\w+)\s*,\s*0\s*,\s*(\d+)\s*\)\s*\]""")
private val PairHelper = Regex("""(?m)^[ \t]*int2 (amMaxI2|amMinI2)\(int2 [^\n]*$""")
private val GuidesInTernary = Regex("""\bacShowGuides\s*\?""")
private val LastFragColor = Regex("""\bgl_FragColor\s*=\s*([^;{}]+);(?=\s*\}\s*$)""")
private val GluedMacro = Regex("""\bAcLayerNorm\(coord\)(?=[A-Za-z_])""")
private val ShaderInput = Regex("""\buniform\s+shader\s+(\w+)\s*;""")
private val IntName = Regex("""\bint\s+(\w+)\b(?!\s*\()""")
private val AllBitsInt = Regex("""\bint\s*\(\s*(?:0[xX][Ff]{8}|4294967295)[uU]?\s*\)""")
private val BareAllBits = Regex("""\b4294967295\b(?![uU])""")
private val VectorShift = Regex("""\b([a-z]\.[xy])\s*(<<|>>)\s*(\(\s*32 - [a-z]\s*\)|\(\s*[a-z] - 32\s*\)|[ns]\b)""")
private val LoopBreak = Regex("""\bif\s*\(\s*([A-Za-z_][\w.]*)\s*>=\s*(\w+)\s*\)\s*break\b""")
private val FloatUniform = Regex("""\buniform\s+float\s+(\w+)\s*;""")
private val IntExtreme = Regex("""(?m)^[ \t]*int (amMaxI|amMinI)\(int [^\n]*$""")

/** Fixes what GLSL accepts and SkSL does not in a translated shader. */
internal fun repairShader(source: String): String {
    var s = source.replace(WholeScreenSize, "(screen.zw)").replace(AllBitsInt, "(-1)").replace(BareAllBits, "4294967295u")
    s = s.replace(VectorShift) { "${it.groupValues[1]} ${it.groupValues[2]} uint(${it.groupValues[3]})" }
    s = s.replace(GuidesAsBool, "if (acShowGuides > 0.5)")
    s = s.replace(ScalarHelper) { it.value + "\n" + vectorOverloads(it.groupValues[1]) }
    // A loop counter compared with a float setting.
    val floats = FloatUniform.findAll(s).map { it.groupValues[1] }.toSet()
    s = s.replace(LoopBreak) { if (it.groupValues[2] in floats) "if (float(${it.groupValues[1]}) >= ${it.groupValues[2]}) break" else it.value }
    s = s.replace(IntExtreme) {
        val name = it.groupValues[1]
        "${it.value}\nfloat $name(float a, float b) { return ${if (name == "amMaxI") "max" else "min"}(a, b); }"
    }
    // The GM packs hand this to a float4 out parameter.
    s = s.replace("half4 gmGenerated=", "float4 gmGenerated=")
    s = s.replace(FloatIndex) { "[int(clamp(float(${it.groupValues[1]}), 0.0, ${it.groupValues[2]}.0))]" }
    s = s.replace(PairHelper) {
        val (name, sign) = it.groupValues[1] to if (it.groupValues[1] == "amMaxI2") ">" else "<"
        it.value + "\nint $name(int a, int b) { return a $sign b ? a : b; }\nfloat $name(float a, float b) { return a $sign b ? a : b; }"
    }
    s = s.replace(GuidesInTernary, "(acShowGuides > 0.5) ?")
    s = withTypedUniforms(s)
    // A macro expansion glued to a longer name, as in "AcLayerNorm(coord)Am".
    s = s.replace(GluedMacro, "amLayer_")
    // texture(name, st) on a picture input.
    for (name in ShaderInput.findAll(s).map { it.groupValues[1] }.toSet()) {
        s = s.replace(Regex("""\btexture\(\s*$name\s*,\s*(\w+)\s*\)""")) { "$name.eval((${it.groupValues[1]}) * screen.zw + screen.xy)" }
    }
    // An int compared with a whole number written as a float.
    for (name in IntName.findAll(s).map { it.groupValues[1] }.toSet() - floats) {
        if (!Regex("""\bfloat\s+$name\b""").containsMatchIn(s)) {
            s = s.replace(Regex("""(?<![\w.])$name(\s*[!=]=\s*)(\d+)\.0(?![\w.])""")) { "$name${it.groupValues[1]}${it.groupValues[2]}" }
        }
    }
    s = s.replace(LastFragColor) { "return half4(${it.groupValues[1]});" }
    // Multi-pass sources write gl_FragColor inside a pass function while main returns its own colour.
    if ("gl_FragColor" in s && "half4 main(" in s && "return amColor;" in s) {
        s = s.replace("gl_FragColor", "amFragColor").replace("return amColor;", "return half4(amFragColor);")
        val declare = "float4 amFragColor;\n"
        s = if (s.startsWith("#version")) s.substringBefore('\n') + "\n" + declare + s.substringAfter('\n') else declare + s
    }
    s = withoutRepeatedFunctions(s)
    val missing = HostValues.filter { (name, _) ->
        Regex("""\b$name\b""").containsMatchIn(s) && !Regex("""\b(?:uniform|const|float2?|int)\s+(?:float2?\s+|int\s+)?$name\b""").containsMatchIn(s)
    }.values.joinToString("") { "$it\n" }
    if (missing.isEmpty()) return s
    if (!s.startsWith("#version")) return missing + s
    return s.substringBefore('\n') + "\n" + missing + s.substringAfter('\n')
}

/** GLSL packs call the int helpers with vectors too. */
private fun vectorOverloads(name: String): String = (2..4).joinToString("\n") { n ->
    val v = "ivec$n"
    val parts = "xyzw".take(n).map { c -> if (name == "amClampI") "$name(x.$c, lo, hi)" else "$name(a.$c, b.$c)" }.joinToString(", ")
    val args = if (name == "amClampI") "$v x, int lo, int hi" else "$v a, $v b"
    "$v $name($args) { return $v($parts); }"
}

/** The host declares every control as float; GLSL compared and converted them implicitly. */
private fun withTypedUniforms(source: String): String {
    var s = source
    for (name in FloatUniform.findAll(source).map { it.groupValues[1] }.toSet()) {
        s = s.replace(Regex("""(?<![\w.])$name(\s*[!=]=\s*)(\d+)(?![\w.])""")) { "$name${it.groupValues[1]}${it.groupValues[2]}.0" }
        s = s.replace(Regex("""\bint\s+(\w+)\s*=\s*$name(\s*[+-]\s*\d+)?\s*;""")) { "int ${it.groupValues[1]} = int($name)${it.groupValues[2]};" }
        s = s.replace(Regex("""\b(u_xlatb\d+(?:\.[xyzw])?)\s*=\s*$name\s*;""")) { "${it.groupValues[1]} = $name != 0.0;" }
        // An int declared from the setting, as in "int codigo = pinning < 3 ? pinning + 1 : 0;".
        s = s.replace(Regex("""(?m)\bint[ \t]+(\w+)[ \t]*=([^;{}\n]*(?<![\w.(])$name(?![\w.])[^;{}\n]*);""")) { m ->
            val value = m.groupValues[2].replace(Regex("""(?<![\w.])(?<!int\()$name(?![\w.])"""), "int($name)")
            if (value.contains('.') || value.contains("float(")) m.value else "int ${m.groupValues[1]} =$value;"
        }
        s = s.replace(Regex("""\bclamp\(\s*$name\s*,\s*(-?\d+)\s*,\s*(-?\d+)\s*\)""")) { "clamp(int($name), ${it.groupValues[1]}, ${it.groupValues[2]})" }
        // Compared with an int variable or constant.
        s = s.replace(Regex("""(?<![\w.])$name(\s*[!=]=\s*)([A-Za-z_]\w*)\b(?![.(])""")) { m ->
            val other = m.groupValues[2]
            if (Regex("""\bint\s+$other\b""").containsMatchIn(source)) "int($name)${m.groupValues[1]}$other" else m.value
        }
    }
    return s
}

/** A helper emitted twice with the same parameter types is kept once. */
private fun withoutRepeatedFunctions(source: String): String {
    var s = source
    val seen = HashSet<String>()
    var from = 0
    while (true) {
        val match = Function.find(s, from) ?: return s
        val types = match.groupValues[2].split(',').joinToString(",") { it.trim().substringBeforeLast(' ') }
        var depth = 0
        var end = -1
        for (i in match.range.last until s.length) {
            if (s[i] == '{') depth++ else if (s[i] == '}' && --depth == 0) { end = i; break }
        }
        if (end < 0) return s
        if (seen.add("${match.groupValues[1]}($types)")) from = end + 1
        else {
            s = s.removeRange(match.range.first, end + 1)
            from = match.range.first
        }
    }
}
