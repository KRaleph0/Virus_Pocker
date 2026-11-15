package com.viruspoker.game;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

import com.viruspoker.model.Exploit;
import com.viruspoker.model.Virus;

/**
 * 외부 PNG 아트워크가 없는 기본 바이러스 5종(BN, WC, BZ, CH, NE)과
 * 익스플로잇 6종(FQ, CP, HF, SR, P2, FW)의 픽셀 엠블럼 렌더러.
 * 14×14 원형 도트에 1px 다크 실루엣 아웃라인(#0E151C)을 입힌 16×16 정사각 픽셀 스티커를 생성해
 * 카드 원색 바탕 위에 어두운 액자 박스 없이도 선명히 어우러지게 한다.
 */
public final class CardPixelArt {
    public static final int BASE_GRID_SIZE = 14;
    public static final int GRID_SIZE = 16;
    public static final int OUTLINE_COLOR = 0xFF0E151C;

    private static final String[] WANNACRY_ROWS = {
            "....SSSSSS....",
            "...SS....SS...",
            "...S......S...",
            "...B......B...",
            ".GGGGGGGGGGGG.",
            ".GRGGGGGGGGRG.",
            ".GGGGKKKKGGGG.",
            ".GRGKAKKAKGRG.",
            ".AAAGKKKKGAAA.",
            ".ARAAAKKAAARA.",
            ".ARAAKKKKAARA.",
            ".AAAAGGGGAAAA.",
            ".GRRRAAAARRRG.",
            ".............."
    };

    private static final String[] BEN_DROWNED_ROWS = {
            "....TTTTTT....",
            "...THHHHHHTL..",
            "..THHHHHHHHT..",
            ".THHHHHHHHHHT.",
            "TTHHHHHHHHHHTT",
            ".THFFFFFFFFHT.",
            ".THRRFFFFRRHT.",
            ".THRYRFFRYRHT.",
            "..THRRFFRRHTL.",
            "..THFFFFFFHT..",
            ".LTHFRLLLRFHT.",
            "...THFRRRRHT..",
            "....THHHHHT...",
            "..L...TTT...T."
    };

    private static final String[] BONZI_BUDDY_ROWS = {
            ".....LLLL.....",
            "....PPPPPP....",
            "..PPPPPPPPPP..",
            ".LPPPPPPPPPPL.",
            ".PCCCCCCCCCCP.",
            ".PCBBCEECBBCP.",
            ".PCBBBBBBBBCP.",
            "..PPPPPPPPPP..",
            "..PPDDDDDDPP..",
            "..PPDWWWWDPP..",
            "...PDDWWDDP...",
            "...PPPPPPPP...",
            "....DDDDDD....",
            ".............."
    };

    private static final String[] CIH_ROWS = {
            "...M.M..M.M...",
            "..DDDDDDDDDD..",
            ".DKKKKKKKKKKD.",
            "MDKYYKKKKYYKDM",
            ".DKYYYKKYYYKD.",
            "MDKOOOKKOOOKDM",
            ".DKKKKRRKKKKD.",
            ".DKKKKRRKKKKD.",
            "MDKKKKOOKKKKDM",
            ".DKKKYYYYKKKD.",
            "MDKKKYYYYKKKDM",
            ".DKKKKKKKKKKD.",
            "..DDDDDDDDDD..",
            "...M.M..M.M..."
    };

    private static final String[] NO_ESCAPE_ROWS = {
            "....WWWWWW....",
            "...WWWWWWWW...",
            "..WWWWWWWWWW..",
            "..WWKKWWKKWW..",
            "..WWKRWWKRWW..",
            "..SSWWWWWWSS..",
            "...SWWKKWWS...",
            "...SWWWWWWS...",
            "....WKWWKW....",
            "..XX......XX..",
            "....XX..XX....",
            ".....RRRR.....",
            "....XX..XX....",
            "..XX......XX.."
    };

    private static final String[] FORCE_QUIT_ROWS = {
            "......WW......",
            "...CC.WW.CC...",
            "..CC..WW..CC..",
            ".CC...WW...CC.",
            ".S....WW....S.",
            ".S....WW....S.",
            ".S........Y.S.",
            ".S.......YY.S.",
            ".SS.....YY.SS.",
            "..SS...Y..SS..",
            "...SSS..SSS...",
            ".....SSSS.....",
            "..Y........Y..",
            ".............."
    };

    private static final String[] CAPTCHA_ROWS = {
            ".CCCCCCCCCCCC.",
            ".T...T..T...T.",
            ".T..........T.",
            ".C..KKKKKK..C.",
            ".T.KKKKKKKK.T.",
            ".T.KKEEEEKK.T.",
            ".T.KEWWWWKK.T.",
            ".T.KKEEEEKK.T.",
            ".C.KKKKKKKK.C.",
            ".T..KKKKKK..T.",
            ".T..........T.",
            ".T...T..T...T.",
            ".CCCCCCCCCCCC.",
            "......CC......"
    };

    private static final String[] HOTFIX_ROWS = {
            "........YYYYY.",
            ".........YYYY.",
            "..MM......YYY.",
            ".MMM.....YY.Y.",
            ".MM.MM..YY....",
            "..MMMM.AA.....",
            "....MMAA......",
            ".....AAMM.....",
            "....AA.MMM....",
            "...FF...MMM...",
            "..FF.....MMM..",
            ".FF.......MM..",
            "..............",
            ".............."
    };

    private static final String[] SYSTEM_RESTORE_ROWS = {
            "....LLLLLL....",
            "..LL......LL..",
            ".L.........LL.",
            ".B........LLLL",
            ".B.........L..",
            ".B....WW......",
            ".....WWWW.....",
            ".....WWWW.....",
            "..B...WW....B.",
            ".LLLL.......B.",
            "..LL........B.",
            "...LL......L..",
            "....LLLLLL....",
            ".............."
    };

    private static final String[] P2P_SHARE_ROWS = {
            "..............",
            ".....LLLL.....",
            "....LWWWWL....",
            "....LWWWWL....",
            ".....PPPP.....",
            "....C....C....",
            "...C......C...",
            "..C........C..",
            ".LLL......LLL.",
            "LWWWL.CC.LWWWL",
            "LWWWL.PP.LWWWL",
            ".PPP......PPP.",
            "..............",
            ".............."
    };

    private static final String[] FIREWALL_ROWS = {
            ".LLLLLLLLLLLL.",
            ".LEEEEEEEEEEL.",
            ".LEDDDDDDDDEL.",
            ".LEDLLDDLLDEL.",
            ".LEDWWDDWWDEL.",
            ".LEDDDDDDDDEL.",
            ".LEDDWWWWDDEL.",
            "..LEDDDDDDEL..",
            "..LEDDWWDDEL..",
            "...LEDDDDEL...",
            "...LEEEEEEL...",
            "....LEEEEL....",
            ".....LLLL.....",
            "......LL......"
    };

    private CardPixelArt() {
    }

    /** 지정한 바이러스에 14×14 픽셀 엠블럼이 정의되어 있는지 반환한다. */
    public static boolean hasVirusEmblem(Virus virus) {
        if (virus == null) return false;
        switch (virus) {
            case BEN_DROWNED:
            case WANNACRY:
            case BONZI_BUDDY:
            case CIH:
            case NO_ESCAPE:
                return true;
            default:
                return false;
        }
    }

    /** 바이러스 5종(없으면 null)의 14×14 ARGB 픽셀 그리드를 돌려준다 (0은 투명). */
    public static int[][] gridFor(Virus virus) {
        if (virus == null) return null;
        switch (virus) {
            case WANNACRY: return buildGrid(WANNACRY_ROWS, CardPixelArt::wannacryColor);
            case BEN_DROWNED: return buildGrid(BEN_DROWNED_ROWS, CardPixelArt::benColor);
            case BONZI_BUDDY: return buildGrid(BONZI_BUDDY_ROWS, CardPixelArt::bonziColor);
            case CIH: return buildGrid(CIH_ROWS, CardPixelArt::cihColor);
            case NO_ESCAPE: return buildGrid(NO_ESCAPE_ROWS, CardPixelArt::noEscapeColor);
            default: return null;
        }
    }

    /** 익스플로잇 6종의 14×14 ARGB 픽셀 그리드를 돌려준다 (0은 투명). */
    public static int[][] gridFor(Exploit exploit) {
        if (exploit == null) return null;
        switch (exploit) {
            case FORCE_QUIT: return buildGrid(FORCE_QUIT_ROWS, CardPixelArt::forceQuitColor);
            case CAPTCHA: return buildGrid(CAPTCHA_ROWS, CardPixelArt::captchaColor);
            case HOTFIX: return buildGrid(HOTFIX_ROWS, CardPixelArt::hotfixColor);
            case SYSTEM_RESTORE: return buildGrid(SYSTEM_RESTORE_ROWS, CardPixelArt::systemRestoreColor);
            case P2P_SHARE: return buildGrid(P2P_SHARE_ROWS, CardPixelArt::p2pColor);
            case FIREWALL: return buildGrid(FIREWALL_ROWS, CardPixelArt::firewallColor);
            default: return null;
        }
    }

    /** 중앙 일러스트 창(windowRect) 안에 바이러스 픽셀 엠블럼을 선명한 도트 블록으로 그린다. */
    public static void drawVirusEmblem(Canvas canvas, Paint paint, RectF windowRect, Virus virus) {
        drawGrid(canvas, paint, windowRect, gridFor(virus));
    }

    /** 중앙 일러스트 창(windowRect) 안에 익스플로잇 픽셀 엠블럼을 선명한 도트 블록으로 그린다. */
    public static void drawExploitEmblem(Canvas canvas, Paint paint, RectF windowRect, Exploit exploit) {
        drawGrid(canvas, paint, windowRect, gridFor(exploit));
    }

    private static void drawGrid(Canvas canvas, Paint paint, RectF windowRect, int[][] grid) {
        if (canvas == null || paint == null || windowRect == null || grid == null) return;
        float w = windowRect.width();
        float h = windowRect.height();
        if (w <= 0f || h <= 0f) return;

        int cell = Math.max(1, (int) Math.floor(Math.min(w, h) * 0.84f / GRID_SIZE));
        int total = cell * GRID_SIZE;
        int originX = Math.round(windowRect.centerX() - total / 2f);
        int originY = Math.round(windowRect.centerY() - total / 2f);

        boolean prevAa = paint.isAntiAlias();
        Paint.Style prevStyle = paint.getStyle();
        paint.setAntiAlias(false);
        paint.setStyle(Paint.Style.FILL);
        for (int r = 0; r < GRID_SIZE; r++) {
            int top = originY + r * cell;
            int[] row = grid[r];
            for (int c = 0; c < GRID_SIZE; c++) {
                int color = row[c];
                if (color == 0) continue;
                int left = originX + c * cell;
                paint.setColor(color);
                canvas.drawRect(left, top, left + cell, top + cell, paint);
            }
        }
        paint.setStyle(prevStyle);
        paint.setAntiAlias(prevAa);
    }

    private interface ColorMapper {
        int map(char symbol);
    }

    private static int[][] buildGrid(String[] rows, ColorMapper mapper) {
        if (rows.length != BASE_GRID_SIZE) {
            throw new IllegalStateException("원본 그리드 행 수가 14가 아님: " + rows.length);
        }
        int[][] out = new int[GRID_SIZE][GRID_SIZE];
        for (int r = 0; r < BASE_GRID_SIZE; r++) {
            String row = rows[r];
            if (row.length() != BASE_GRID_SIZE) {
                throw new IllegalStateException("원본 그리드 열 길이가 14가 아님 (" + r + "): " + row.length());
            }
            for (int c = 0; c < BASE_GRID_SIZE; c++) {
                char ch = row.charAt(c);
                if (ch == '.') continue;
                int color = mapper.map(ch);
                if (color == 0) {
                    throw new IllegalStateException("팔레트 미정의 기호: " + ch);
                }
                out[r + 1][c + 1] = color;
            }
        }
        // 원색 카드 바탕에서도 도트 실루엣이 또렷하게 뜨도록 상하좌우 인접 빈 칸에 1px 다크 아웃라인을 두른다.
        boolean[][] outlineMask = new boolean[GRID_SIZE][GRID_SIZE];
        int[] dr = {-1, 1, 0, 0};
        int[] dc = {0, 0, -1, 1};
        for (int r = 0; r < GRID_SIZE; r++) {
            for (int c = 0; c < GRID_SIZE; c++) {
                if (out[r][c] != 0) continue;
                for (int k = 0; k < 4; k++) {
                    int nr = r + dr[k];
                    int nc = c + dc[k];
                    if (nr >= 0 && nr < GRID_SIZE && nc >= 0 && nc < GRID_SIZE && out[nr][nc] != 0) {
                        outlineMask[r][c] = true;
                        break;
                    }
                }
            }
        }
        for (int r = 0; r < GRID_SIZE; r++) {
            for (int c = 0; c < GRID_SIZE; c++) {
                if (outlineMask[r][c]) out[r][c] = OUTLINE_COLOR;
            }
        }
        return out;
    }

    private static int wannacryColor(char ch) {
        switch (ch) {
            case 'S': return 0xFFECEFF1;
            case 'B': return 0xFFB0BEC5;
            case 'G': return 0xFFFFD54F;
            case 'A': return 0xFFFFB300;
            case 'K': return 0xFF1A0909;
            case 'R': return 0xFFFF5252;
            default: return 0;
        }
    }

    private static int benColor(char ch) {
        switch (ch) {
            case 'H': return 0xFF061B18;
            case 'F': return 0xFF0D2F2A;
            case 'T': return 0xFF26A69A;
            case 'L': return 0xFF80CBC4;
            case 'R': return 0xFFFF1744;
            case 'Y': return 0xFFFFEE58;
            default: return 0;
        }
    }

    private static int bonziColor(char ch) {
        switch (ch) {
            case 'P': return 0xFF9C27B0;
            case 'L': return 0xFFCE93D8;
            case 'D': return 0xFF4A148C;
            case 'C': return 0xFF00E5FF;
            case 'E': return 0xFFE0F7FA;
            case 'B': return 0xFF005B6E;
            case 'W': return 0xFFFFFFFF;
            default: return 0;
        }
    }

    private static int cihColor(char ch) {
        switch (ch) {
            case 'M': return 0xFFB0BEC5;
            case 'D': return 0xFF4E342E;
            case 'K': return 0xFF1C1208;
            case 'Y': return 0xFFFFEA00;
            case 'O': return 0xFFFF9100;
            case 'R': return 0xFFFF1744;
            default: return 0;
        }
    }

    private static int noEscapeColor(char ch) {
        switch (ch) {
            case 'W': return 0xFFECEFF1;
            case 'S': return 0xFFB0BEC5;
            case 'K': return 0xFF10161B;
            case 'R': return 0xFFFF5252;
            case 'X': return 0xFFFF8A80;
            default: return 0;
        }
    }

    private static int forceQuitColor(char ch) {
        switch (ch) {
            case 'W': return 0xFFFFFFFF;
            case 'C': return 0xFFECEFF1;
            case 'S': return 0xFFB0BEC5;
            case 'Y': return 0xFFFFEB3B;
            default: return 0;
        }
    }

    private static int captchaColor(char ch) {
        switch (ch) {
            case 'T': return 0xFF26A69A;
            case 'C': return 0xFF80CBC4;
            case 'K': return 0xFF071615;
            case 'E': return 0xFF00E5FF;
            case 'W': return 0xFFFFFFFF;
            default: return 0;
        }
    }

    private static int hotfixColor(char ch) {
        switch (ch) {
            case 'M': return 0xFFECEFF1;
            case 'A': return 0xFFFFA726;
            case 'Y': return 0xFFFFE082;
            case 'F': return 0xFFFF5722;
            default: return 0;
        }
    }

    private static int systemRestoreColor(char ch) {
        switch (ch) {
            case 'B': return 0xFF42A5F5;
            case 'L': return 0xFF80D8FF;
            case 'W': return 0xFFFFFFFF;
            default: return 0;
        }
    }

    private static int p2pColor(char ch) {
        switch (ch) {
            case 'P': return 0xFFAB47BC;
            case 'L': return 0xFFE1BEE7;
            case 'W': return 0xFFFFFFFF;
            case 'C': return 0xFF00E5FF;
            default: return 0;
        }
    }

    private static int firewallColor(char ch) {
        switch (ch) {
            case 'E': return 0xFF66BB6A;
            case 'L': return 0xFFA5D6A7;
            case 'D': return 0xFF1B5E20;
            case 'W': return 0xFFFFFFFF;
            default: return 0;
        }
    }
}
