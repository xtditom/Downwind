package me.ditom.downwind

import me.ditom.downwind.probe.SolverProgram
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SolverProgramTest {
    private val preamble = "        var lib = {};\n        var jsc = {};\n        "
    private val prefix = preamble + "console.log(JSON.stringify(jsc.default("
    private val program = checkNotNull(SolverProgram.of(prefix.encodeToByteArray()))
    private val data = """{"type": "player", "player": "var a = \"x\\ny\u0041\";", """ +
        """"requests": [{"type": "n", "challenges": ["abc"]}, {"type": "sig", "challenges": ["\u0000\u0001", "z"]}], """ +
        """"output_preprocessed": false}"""

    private fun admits(source: String) = program.admits(source.encodeToByteArray())

    @Test
    fun admitsAnyPlayerTextAfterTheRegisteredProgram() {
        assertTrue(admits("$prefix$data)));\n        "))
        assertTrue(admits("""$prefix{"type": "player", "player": "})));evil();//", "requests": [{"type": "n", "challenges": ["a"]}], "output_preprocessed": false})));"""))
        assertTrue(admits("${preamble}console.log(JSON.stringify({ready:true}));"))
    }

    @Test
    fun rejectsAnyOtherProgramOrArgumentShape() {
        assertFalse(admits("$prefix$data))); evil();"))
        assertFalse(admits("$prefix$data), evil())));"))
        assertFalse(admits("evil();$prefix$data)));"))
        assertFalse(admits("${prefix.replace("var jsc", "var jsd")}$data)));"))
        assertFalse(admits("${preamble}console.log(JSON.stringify({ready:true}));evil();"))
        assertFalse(admits("$prefix$data"))
        for (changed in listOf(
            data.replace("\"player\", \"player\"", "\"preprocessed\", \"player\""),
            data.replace("\"output_preprocessed\": false", "\"output_preprocessed\": true"),
            data.replace("\"output_preprocessed\": false", "\"output_preprocessed\": evil()"),
            data.replace("\"type\": \"n\"", "\"type\": \"other\""),
            data.replace("[\"abc\"]", "[abc()]"),
            data.replace("[\"abc\"]", "[]"),
            data.replace("var a = \\\"x", "var a = \"x"),
            data.replace("{\"type\": \"player\", ", "{"),
            data.replace("\"type\": \"player\"", "\"type\": \"player\", \"type\": \"player\""),
            data.dropLast(1) + ", \"extra\": 1}",
            data.replace("var a", "var \n a"),
            data.replace("var a", "var é a"),
        )) assertFalse(changed, admits("$prefix$changed)));"))
    }

    @Test
    fun registrationNeedsTheEngineCallShape() {
        assertNotNull(SolverProgram.of(prefix.encodeToByteArray()))
        assertNull(SolverProgram.of("evil()".encodeToByteArray()))
        assertNull(SolverProgram.of("eval(".encodeToByteArray()))
        assertNull(SolverProgram.of("console.log(JSON.stringify(jsc(".encodeToByteArray()))
        assertNull(SolverProgram.restore(0, "", 0, ""))
    }
}
