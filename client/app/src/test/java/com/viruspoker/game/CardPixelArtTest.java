package com.viruspoker.game;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.viruspoker.model.Exploit;
import com.viruspoker.model.Virus;

import org.junit.Test;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

/**
 * {@link CardPixelArt} 14×14 픽셀 그리드 크기·전 종목 커버리지·색상 팔레트 무결성 검증.
 */
public class CardPixelArtTest {
    @Test
    public void virusEmblemsCoverExactlyTheFiveWithoutBitmapArt() {
        Set<Virus> expected = EnumSet.of(
                Virus.BEN_DROWNED,
                Virus.WANNACRY,
                Virus.BONZI_BUDDY,
                Virus.CIH,
                Virus.NO_ESCAPE
        );
        for (Virus virus : Virus.values()) {
            if (expected.contains(virus)) {
                assertTrue(virus + " 엠블럼 필요", CardPixelArt.hasVirusEmblem(virus));
                assertValidGrid(CardPixelArt.gridFor(virus), virus.name());
            } else {
                assertFalse(virus + "는 기존 48px/137px PNG 사용", CardPixelArt.hasVirusEmblem(virus));
                assertNull(CardPixelArt.gridFor(virus));
            }
        }
    }

    @Test
    public void exploitEmblemsCoverAllSixExploits() {
        for (Exploit exploit : Exploit.values()) {
            int[][] grid = CardPixelArt.gridFor(exploit);
            assertNotNull(exploit + " 엠블럼 필요", grid);
            assertValidGrid(grid, exploit.name());
        }
    }

    @Test
    public void gridsUseOpaqueArgbColorsAndMultiplePaletteTones() {
        for (Virus virus : Virus.values()) {
            int[][] grid = CardPixelArt.gridFor(virus);
            if (grid != null) {
                assertMultiTone(grid, virus.name());
            }
        }
        for (Exploit exploit : Exploit.values()) {
            assertMultiTone(CardPixelArt.gridFor(exploit), exploit.name());
        }
    }

    private static void assertValidGrid(int[][] grid, String label) {
        assertNotNull(label, grid);
        assertEquals("원본 그리드 크기", 14, CardPixelArt.BASE_GRID_SIZE);
        assertEquals("외곽선 포함 그리드 크기", 16, CardPixelArt.GRID_SIZE);
        assertEquals(label + " 행 수", CardPixelArt.GRID_SIZE, grid.length);
        int filled = 0;
        int outline = 0;
        for (int r = 0; r < CardPixelArt.GRID_SIZE; r++) {
            assertEquals(label + " 열 길이 row=" + r, CardPixelArt.GRID_SIZE, grid[r].length);
            for (int c = 0; c < CardPixelArt.GRID_SIZE; c++) {
                int argb = grid[r][c];
                if (argb != 0) {
                    assertEquals(label + " 불투명 픽셀", 0xFF000000, argb & 0xFF000000);
                    if (argb == CardPixelArt.OUTLINE_COLOR) {
                        outline++;
                    } else {
                        filled++;
                    }
                }
            }
        }
        assertTrue(label + " 유효 픽셀 수 충분", filled >= 40);
        assertTrue(label + " 1px 다크 실루엣 아웃라인 존재", outline >= 12);
    }

    private static void assertMultiTone(int[][] grid, String label) {
        Set<Integer> colors = new HashSet<>();
        for (int[] row : grid) {
            for (int px : row) {
                if (px != 0) colors.add(px);
            }
        }
        assertTrue(label + " 최소 3색 이상 멀티컬러 구성", colors.size() >= 3);
    }
}
