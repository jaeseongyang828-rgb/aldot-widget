package io.github.guest01.aldotwidget.data

import io.github.guest01.aldotwidget.data.api.LineDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 회선 목록 순서(끌어서 바꾸기)와 대표회선 찾기 (v1.4.2).
 *
 * 순서는 화면과 위젯 설정이 함께 쓰는 값이라, 저장된 순서에 없는 회선(새 회선)이 사라지지 않고
 * 서버 순서대로 뒤에 붙는지, 해지된 회선의 값이 남아도 무시하는지를 확인한다.
 */
class LineOrderTest {

    private fun line(id: String, name: String = "요금제 $id") =
        UsageLine(entrId = id, xuserId = "X$id", phoneMasked = "010-0$id", planName = name)

    private val lines = listOf(line("E1"), line("E2"), line("E3"))

    @Test
    fun `저장한 순서대로 회선을 늘어놓는다`() {
        val ordered = orderedLines(lines, listOf("E3", "E1", "E2"))
        assertEquals(listOf("E3", "E1", "E2"), ordered.map { it.entrId })
    }

    @Test
    fun `순서에 없는 새 회선은 서버 순서대로 뒤에 붙는다`() {
        val ordered = orderedLines(lines, listOf("E3"))
        assertEquals(listOf("E3", "E1", "E2"), ordered.map { it.entrId })
    }

    @Test
    fun `목록에서 사라진 회선의 순서 값은 무시한다`() {
        val ordered = orderedLines(lines, listOf("GONE", "E2", "E1", "GONE2"))
        assertEquals(listOf("E2", "E1", "E3"), ordered.map { it.entrId })
    }

    @Test
    fun `순서를 정한 적이 없으면 서버가 준 순서 그대로`() {
        assertEquals(lines, orderedLines(lines, emptyList()))
        assertEquals(listOf("E2", "E1", "E3"), orderedLines(listOf(line("E2"), line("E1"), line("E3")), emptyList()).map { it.entrId })
    }

    @Test
    fun `회선이 하나면 순서 값이 있어도 그대로`() {
        val single = listOf(line("E1"))
        assertEquals(single, orderedLines(single, listOf("E1", "E2")))
    }

    @Test
    fun `앞뒤 공백이 있는 값도 같은 회선으로 본다`() {
        val ordered = orderedLines(lines, listOf(" E3 ", "E1"))
        assertEquals(listOf("E3", "E1", "E2"), ordered.map { it.entrId })
    }

    @Test
    fun `저장할 순서는 목록에 있는 회선만 오름차순 정리 없이 그대로 남긴다`() {
        assertEquals(listOf("E3", "E1", "E2"), lineOrderOf(lines, listOf("E3", "E3", "GONE", "E1", "E2")))
        assertEquals(emptyList<String>(), lineOrderOf(lines, listOf("GONE")))
    }

    @Test
    fun `저장 상태의 순서를 적용한 목록`() {
        val state = UsageState(lines = lines, lineOrder = listOf("E2", "E3", "E1"))
        assertEquals(listOf("E2", "E3", "E1"), state.linesInOrder().map { it.entrId })
    }

    @Test
    fun `화면에 보이는 회선만 바꾼 순서는 나머지 회선의 자리를 지킨다`() {
        val four = listOf(line("E1"), line("E2"), line("E3"), line("E4"))
        // 위젯 설정이 E2·E3만 보여 주고 그 둘의 순서를 바꿨을 때
        val merged = mergeLineOrder(four, emptyList(), listOf("E3", "E2"))
        assertEquals(listOf("E1", "E3", "E2", "E4"), merged)
        // 가려진 회선은 저장값에서도 사라지지 않아 앱 화면 순서가 그대로다
        assertEquals(listOf("E1", "E3", "E2", "E4"), orderedLines(four, merged).map { it.entrId })
    }

    @Test
    fun `전체 목록에서 바꾼 순서는 lineOrderOf와 같은 값을 만든다`() {
        val state = UsageState(lines = lines, lineOrder = listOf("E1", "E2", "E3"))
        assertEquals(
            listOf("E3", "E2", "E1"),
            reorderedLineOrder(state, listOf("E3", "E2", "E1")),
        )
        assertEquals(reorderedLineOrder(state, listOf("E2", "E3", "E1")), lineOrderOf(lines, listOf("E2", "E3", "E1")))
    }

    @Test
    fun `화면이 본 목록과 지금 목록이 맞지 않으면 저장된 순서를 건드리지 않는다`() {
        val state = UsageState(lines = lines, lineOrder = listOf("E3", "E1", "E2"))
        // 화면을 그린 사이 사라진 회선이 섞여 있으면 지금 순서를 그대로 둔다
        assertEquals(listOf("E3", "E1", "E2"), reorderedLineOrder(state, listOf("GONE", "E2")))
        // 회선이 하나뿐인 순서는 저장하지 않는다
        assertEquals(listOf("E3", "E1", "E2"), reorderedLineOrder(state, listOf("E2")))
    }

    @Test
    fun `대표 표시가 있는 회선을 대표회선으로 본다`() {
        val flagged = listOf(line("E1"), line("E2").copy(primary = true), line("E3"))
        assertEquals("E2", primaryLine(flagged)?.entrId)
    }

    @Test
    fun `대표 표시가 없으면 목록 첫 번째가 대표회선`() {
        assertEquals("E1", primaryLine(lines)?.entrId)
        assertNull(primaryLine(emptyList()))
    }

    @Test
    fun `서버가 대표회선 여부를 Y나 1로 보내면 대표회선으로 읽는다`() {
        assertTrue(LineDto(entrId = "E1", xuserId = "X1", repYn = "Y").toUsageLine()!!.primary)
        assertTrue(LineDto(entrId = "E1", xuserId = "X1", repLineYn = "1").toUsageLine()!!.primary)
        assertTrue(LineDto(entrId = "E1", xuserId = "X1", repYn = " true ").toUsageLine()!!.primary)
        assertFalse(LineDto(entrId = "E1", xuserId = "X1", repYn = "N").toUsageLine()!!.primary)
        assertFalse(LineDto(entrId = "E1", xuserId = "X1").toUsageLine()!!.primary)
    }

    /**
     * v1.4.5: 대표회선을 알리는 이름이 사이트마다 달라서 아는 이름을 모두 본다.
     * 어느 이름으로 와도(Y·yes·1·true) 대표회선으로 읽고, 아닌 값(N·0·false·빈 값)은 그냥 회선이다.
     */
    @Test
    fun `대표회선을 알리는 여러 이름을 모두 읽는다`() {
        val flags: List<(LineDto, String?) -> LineDto> = listOf(
            { dto, value -> dto.copy(repYn = value) },
            { dto, value -> dto.copy(repLineYn = value) },
            { dto, value -> dto.copy(rprsYn = value) },
            { dto, value -> dto.copy(rprsLineYn = value) },
            { dto, value -> dto.copy(rprsSvcYn = value) },
            { dto, value -> dto.copy(mainYn = value) },
            { dto, value -> dto.copy(mainLineYn = value) },
            { dto, value -> dto.copy(basEntrYn = value) },
            { dto, value -> dto.copy(repNoYn = value) },
            { dto, value -> dto.copy(rprsNoYn = value) },
        )
        for (setFlag in flags) {
            val base = LineDto(entrId = "E1", xuserId = "X1")
            for (yes in listOf("Y", "y", "yes", "1", "true", " TRUE ")) {
                assertTrue("대표 값 $yes", setFlag(base, yes).toUsageLine()!!.primary)
            }
            for (no in listOf("N", "0", "false", "", "  ", null)) {
                assertFalse("대표 아닌 값 $no", setFlag(base, no).toUsageLine()!!.primary)
            }
        }
    }

    @Test
    fun `여러 이름 중 하나만 대표여도 대표회선으로 읽고 대표회선을 목록 첫 줄이 아닌 곳에서도 찾는다`() {
        val parsed = listOf(
            LineDto(entrId = "E1", xuserId = "X1", ppNm = "요금제 A", rprsYn = "N"),
            LineDto(entrId = "E2", xuserId = "X2", ppNm = "요금제 B"),
            LineDto(entrId = "E3", xuserId = "X3", ppNm = "요금제 C", mainLineYn = "Y", repYn = "N"),
        ).toUsageLines()
        assertEquals("E3", primaryLine(parsed)?.entrId)
    }

    @Test
    fun `저장 형식으로 바꿨다가 되돌려도 순서와 대표회선 키가 남는다`() {
        val state = UsageState(
            lines = lines,
            selectedEntrId = "E2",
            lastPrimaryKey = "E2",
            lineOrder = listOf("E2", "E3", "E1"),
        )
        assertEquals(state, UsageStateJson.decode(UsageStateJson.encode(state)))
    }

    @Test
    fun `순서와 대표회선이 없던 예전 저장값도 읽는다`() {
        val json = """{"snapshot":null,"status":"OK","lines":[{"entrId":"E1","xuserId":"X1"}]}"""
        val state = UsageStateJson.decode(json)
        assertEquals(emptyList<String>(), state.lineOrder)
        assertNull(state.lastPrimaryKey)
        assertFalse(state.lines.single().primary)
    }
}
