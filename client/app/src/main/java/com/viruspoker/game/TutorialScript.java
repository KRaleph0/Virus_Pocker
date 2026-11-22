package com.viruspoker.game;

import android.view.View;

import com.viruspoker.ai.model.NpcProfile;
import com.viruspoker.engine.LocalGame;
import com.viruspoker.model.Action;
import com.viruspoker.model.Card;
import com.viruspoker.model.Exploit;
import com.viruspoker.model.GameEvent;
import com.viruspoker.model.GameView;
import com.viruspoker.model.Phase;
import com.viruspoker.model.Virus;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 튜토리얼 대본: NPC 루크(안내)와 바이트(3P, 분위기 메이커)가 직접 판에 앉아 주고받으며 한 단계씩 알려 준다.
 * 손패·격리소·봇의 수는 물론 내가 고를 카드와 이름까지 하이라이트로 정해 두어, 몇 번을 해도 같은 장면이 나온다.
 *
 * 기본 규칙
 * 1. 게임 소개 → 손패 → 판정 규칙
 * 2. 진실 말하기: WannaCry를 "WannaCry"라고 루크에게 → 루크가 맞혀서 내가 먹음 → 다시 내 차례
 * 3. 거짓말하기: CIH를 "MEMZ"라고 루크에게 → 루크가 속아서 먹음
 * 4. 판정하기: 루크가 No Escape를 "CIH"라고 줌 → "가짜" → 루크가 다시 먹음
 * 5. 넘기기: 루크가 BonziBuddy를 진짜로 줌 → 몰래 보고 바이트에게 → 바이트가 틀려서 먹음
 * 6. 위험도 막대 → 패배 조건
 * 익스플로잇 (기본 규칙을 다 배운 뒤 킷을 추가)
 * 7. 바이트가 강제종료로 나에게 턴을 넘김 (상대가 쓰는 익스플로잇)
 * 8. 핫픽스로 내 격리소의 WannaCry를 바이트에게 (바이트 WannaCry 3장)
 * 마무리
 * 9. 남은 WannaCry를 바이트에게 진짜로 → 바이트가 겁먹고 "가짜" → 4장째를 먹고 패배
 *
 * 설명 단계는 대사 여러 줄을 넘기며 보고, 그동안 봇은 기다린다. 행동 단계에서는 밝힌 곳만 누를 수 있다.
 */
final class TutorialScript {
    private static final int ME = 0;
    private static final int LUKE = 1;
    private static final int BYTE = 2;
    private static final String NL = "\n";

    /** 대화하는 NPC (초상은 카탈로그의 루크·바이트 리소스를 쓴다). */
    static final CoachMarkView.Speaker LUKE_SAYS = new CoachMarkView.Speaker(
            NpcProfile.LUKE.name, NpcProfile.LUKE.accentColor, NpcProfile.LUKE.portraitRes);
    static final CoachMarkView.Speaker BYTE_SAYS = new CoachMarkView.Speaker(
            NpcProfile.BYTE.name, NpcProfile.BYTE.accentColor, NpcProfile.BYTE.portraitRes);

    /** 진실 연습에 줄 카드 (먹고 나서 핫픽스로 바이트에게 떠넘긴다). 마무리에도 한 장 더 쓴다. */
    private static final Virus WANNACRY = Virus.WANNACRY;
    /** 거짓말 연습에 줄 카드와 그때 말할 이름. */
    private static final Virus LIE_CARD = Virus.CIH;
    private static final Virus LIE_CLAIM = Virus.MEMZ;
    /** 넘기기 연습에서 루크가 진짜로 주고, 내가 바이트에게 진짜로 넘기는 카드. */
    private static final Virus PASS_CARD = Virus.BONZI_BUDDY;

    /** 게임 화면이 대본에 내주는 것. */
    interface Host {
        GameView view();
        boolean busy();
        boolean overlayShowing();
        /** 손패에서 고른 카드의 종류 (안 골랐으면 null). */
        Virus selectedVirus();
        boolean pickerShowing();
        /** 익스플로잇을 쓸 상대를 고르는 중인지. */
        boolean exploitTargeting();
        View hand();
        View handCard(Virus virus);
        View seat(int id);
        View pickerOption(Virus virus);
        View myQuarantine();
        View myDanger();
        View exploitCard();
        View doubtButton();
        View passButton();
        void resumeBots();
        /** 진행 중인 판을 바꾸고 바뀐 상태를 화면에 알린다. */
        void change(Consumer<LocalGame> change);
        void finishTutorial();
    }

    /** 설명 대사 한 줄: 누가, 어디를 밝히며, 무엇을 말하는지. */
    private static final class Line {
        final CoachMarkView.Speaker who;
        final Supplier<View> target;
        final String text;

        Line(CoachMarkView.Speaker who, Supplier<View> target, String text) {
            this.who = who;
            this.target = target;
            this.text = text;
        }
    }

    private enum Step {
        INTRO, HAND, RULES,
        PLAY_TRUTH, TRUTH_RESULT,
        PLAY_LIE, LIE_RESULT,
        RESPOND_DOUBT, DOUBT_RESULT,
        PASS, PASS_RESULT,
        DANGER_METER, LOSS,
        KIT, OPP_EXPLOIT, OPP_EXPLOIT_RESULT,
        MY_EXPLOIT, MY_EXPLOIT_RESULT,
        FINAL_PLAY, ENDING, DONE
    }

    private final Host host;
    private final CoachMarkView coach;
    private Step step = Step.INTRO;
    /** 설명 단계에서 지금 보여 주는 대사 번호. */
    private int line;
    /** 막힌 행동 안내 — 다음 행동 단계가 바뀔 때까지 말풍선에 띄운다. */
    private String notice;
    /** 봇이 대본의 수를 이미 뒀는지 — 연출이 끝나기 전에 같은 수를 또 두지 않게. */
    private boolean lukeLied;
    private boolean lukeGavePass;
    private boolean byteQuit;

    TutorialScript(Host host, CoachMarkView coach) {
        this.host = host;
        this.coach = coach;
    }

    static String name(int id) {
        return id == LUKE ? LUKE_SAYS.name : id == BYTE ? BYTE_SAYS.name : "나";
    }

    /** 정해 둔 판: 내가 먼저, 바이트 격리소에는 WannaCry 2장. 익스플로잇은 처음엔 꺼져 있다. */
    static LocalGame newGame() {
        List<Virus> mine = Arrays.asList(Virus.WANNACRY, Virus.WANNACRY, Virus.MEMZ, Virus.CIH,
                Virus.BEN_DROWNED, Virus.ILOVEYOU);
        List<Virus> luke = Arrays.asList(Virus.NO_ESCAPE, Virus.NO_ESCAPE, Virus.YOU_ARE_AN_IDIOT,
                Virus.BONZI_BUDDY, Virus.BONZI_BUDDY, Virus.CIH);
        List<Virus> bytes = Arrays.asList(Virus.ILOVEYOU, Virus.BEN_DROWNED, Virus.MEMZ,
                Virus.CIH, Virus.YOU_ARE_AN_IDIOT, Virus.NO_ESCAPE);
        List<Virus> none = Collections.emptyList();
        return new LocalGame(Arrays.asList(mine, luke, bytes),
                Arrays.asList(none, none, Arrays.asList(Virus.WANNACRY, Virus.WANNACRY)), ME);
    }

    // ---- 봇 대본 ----

    /** 설명 중에는 null(기다림). 행동 단계에서는 장면에 맞는 수를 둔다. */
    Action botDecide(int pid, GameView v) {
        if (isExplaining()) return null;
        if (v.phase == Phase.PLAY) {
            if (pid == LUKE && step == Step.RESPOND_DOUBT && !lukeLied) {
                lukeLied = true;
                return Action.play(cardOf(v, Virus.NO_ESCAPE), ME, Virus.CIH);   // 거짓말
            }
            if (pid == LUKE && step == Step.PASS && !lukeGavePass) {
                lukeGavePass = true;
                return Action.play(cardOf(v, PASS_CARD), ME, PASS_CARD);        // 진짜
            }
            if (pid == BYTE && step == Step.OPP_EXPLOIT && !byteQuit && v.canUseExploit()) {
                byteQuit = true;
                return Action.useExploit(ME, -1);                                // 강제종료 → 나에게 턴
            }
            return null;
        }
        if (v.phase == Phase.RESPOND) {
            if (pid == LUKE) return Action.declare(true);   // 진짜는 맞히고, 거짓말엔 속아 준다
            if (pid == BYTE) return Action.declare(false);  // 겁먹고 "가짜" — 진짜라서 틀린다
        }
        return null;
    }

    private static int cardOf(GameView v, Virus virus) {
        for (Card c : v.hand) {
            if (c.virus == virus) return c.id;
        }
        return v.hand.get(0).id;
    }

    // ---- 내 행동 확인 ----

    /** 대본과 다른 행동이면 안내 문구(막음), 아니면 null. 하이라이트로 이미 막지만 혹시 모를 경우의 안전장치. */
    String check(Action a) {
        GameView v = host.view();
        if (a.type == Action.Type.PLAY) {
            Virus actual = null;
            for (Card c : v.hand) {
                if (c.id == a.cardId) actual = c.virus;
            }
            boolean ok;
            switch (step) {
                case PLAY_TRUTH:
                    ok = actual == WANNACRY && a.claim == WANNACRY && a.target == LUKE;
                    break;
                case PLAY_LIE:
                    ok = actual == LIE_CARD && a.claim == LIE_CLAIM && a.target == LUKE;
                    break;
                case FINAL_PLAY:
                    ok = actual == WANNACRY && a.claim == WANNACRY && a.target == BYTE;
                    break;
                default:
                    ok = false;
            }
            if (!ok) return block("표시된 카드와 선언을 선택하십시오.");
        }
        if (a.type == Action.Type.USE_EXPLOIT && (step != Step.MY_EXPLOIT || a.target != BYTE)) {
            return block("핫픽스는 바이트에게 실행하십시오.");
        }
        if (a.type == Action.Type.PASS && a.claim != PASS_CARD) {
            return block("표시된 선언을 선택하십시오.");
        }
        notice = null;
        return null;
    }

    private String block(String message) {
        notice = message;
        return message;
    }

    // ---- 대사 ----

    private Line luke(Supplier<View> target, String text) {
        return new Line(LUKE_SAYS, target, text);
    }

    private Line bytes(Supplier<View> target, String text) {
        return new Line(BYTE_SAYS, target, text);
    }

    /** 설명 단계의 대사들. 행동 단계면 null. */
    private Line[] lines(Step s) {
        Supplier<View> none = () -> null;
        Supplier<View> lukeSeat = () -> host.seat(LUKE);
        Supplier<View> byteSeat = () -> host.seat(BYTE);
        switch (s) {
            case INTRO:
                return new Line[]{
                        // 연출(초상 표정이 생기면): 루크가 HUD 렌즈를 징- 조절
                        luke(lukeSeat, "시스템 보안 승인 완료. '바이러스 포커' 테이블 접속을 환영합니다. 전반적인 가이드 및 통제관을 맡은 루크입니다."),
                        // 연출(초상 표정이 생기면): 바이트 화면에 픽셀 썩소, 헤드셋을 만지작
                        bytes(byteSeat, "짠! 이 판의 영원한 메인 스트리머, 바이트 님 등장이다! 내 입에서 나오는 말의 90%는 거짓말이지만, 재미 하나는 보장한다고!"),
                        luke(none, "바이러스 포커는 상대의 심리와 데이터 오차를 이용하는 블러핑 게임입니다." + NL
                                + "바이러스 카드를 넘기며 타입을 선언하지만, 그 내용의 진위 여부는 보장되지 않습니다."),
                        bytes(none, "속이고, 간파하고, 독박 씌우는 거지!" + NL
                                + "처리 못한 바이러스는 자기 '격리소'에 처박히는데, 너무 쌓이면 그대로 셧다운(패배)이야."),
                        luke(none, "이론 설명보다는 실전 시뮬레이션을 한 차례 돌려보는 것이 효율적입니다. 차근차근 짚어보죠."),
                };
            case HAND:
                return new Line[]{
                        luke(host::hand, "사용자에게 분배된 것이 손패 데이터입니다." + NL
                                + "차례가 오면 카드 1장을 선택해 넘기며 \"이것은 ○○ 바이러스다\"라고 선언하십시오." + NL
                                + "진실을 말할지, 교란용 가짜 로그를 칠지는 사용자의 판단입니다."),
                        bytes(host::hand, "참고로 난 정직하게 말하면 입안에 가시가 돋치는 타입이야."),
                };
            case RULES:
                return new Line[]{
                        luke(lukeSeat, "카드를 제시받은 플레이어는 선언의 진위 여부를 판정합니다." + NL
                                + "판정이 정확하면 카드를 낸 플레이어가, 틀리면 판정자가 카드를 인수합니다."),
                        bytes(byteSeat, "인수된 카드는 그대로 격리소 행! 그리고 억울하게 카드를 가져간 불쌍한 녀석이 다음 차례를 잡는 거지."),
                        luke(lukeSeat, "첫 시험입니다. 저에게 카드를 1장 넘겨보십시오."),
                };
            case TRUTH_RESULT:
                return new Line[]{
                        luke(host::myQuarantine, "렌즈 데이터 검증 완료. 사실대로 선언하셨고, 저는 '진짜'로 판정했습니다." + NL
                                + "판정이 적중했으므로 카드는 제시한 사용자가 인수합니다. 격리소에 WannaCry 1장이 쌓였습니다."),
                        // 연출(초상 표정이 생기면): 바이트 모니터에 ㅋㅋㅋ 픽셀
                        bytes(byteSeat, "크하하! 정직하게 말해서 자기 격리소만 채웠네! 이래서 이 게임이 거짓말을 부르는 거라고!"),
                        luke(lukeSeat, "차례가 다시 사용자에게 돌아왔군요. 이번엔 거짓 선언을 전송해보십시오."),
                };
            case LIE_RESULT:
                return new Line[]{
                        luke(lukeSeat, "...'진짜'라고 판정했습니다만, 데이터가 조작되어 있었군요. 제 미스입니다. 카드는 제가 인수하죠."),
                        // 연출(초상 표정이 생기면): 바이트 화면에 [ERROR: BAD_INPUT]
                        bytes(byteSeat, "캬! 깐깐한 베테랑 요원님도 속으려면 꼼짝없이 속는구만!"),
                        luke(lukeSeat, "...계산 오차일 뿐입니다. 다시 제 차례군요. 이번엔 제가 카드를 제출하겠습니다."),
                };
            case DOUBT_RESULT:
                return new Line[]{
                        luke(lukeSeat, "간파당했군요. 거짓 선언이 발각되면 넘긴 자가 책임을 집니다. 카드는 회수하겠습니다."),
                        bytes(byteSeat, "쯧쯧, 뉴비 가르쳐주려고 일부러 어설프게 거짓말한 척하는 것 좀 봐라."),
                        luke(lukeSeat, "...노코멘트하겠습니다. 제 차례가 유지되었으니 하나 더 중요한 메커니즘을 보여드리죠."),
                };
            case PASS_RESULT:
                return new Line[]{
                        // 연출(초상 표정이 생기면): 바이트 화면에 돋보기 아이콘
                        bytes(byteSeat, "흠... 가짜라고 봤는데... 칫, 진짜였잖아! 카드는 내가 가져간다."),
                        luke(lukeSeat, "제출받은 카드는 제3자에게 동일하게 판정을 넘길 수 있습니다. 확실한 데이터가 없을 때 쓰는 회피책이죠." + NL
                                + "단, 한 번 확인한 카드는 판정할 수 없고 반드시 다른 사람에게 넘겨야 합니다."),
                };
            case DANGER_METER:
                return new Line[]{
                        luke(host::myDanger, "이 게이지는 위험도입니다. 격리소가 붕괴 임계점에 가까워질수록 붉게 과열됩니다."),
                        // 연출(초상 표정이 생기면): 바이트 화면에 붉은 사이렌이 깜빡
                        bytes(byteSeat, "자리에 하나씩 붙어 있지. 지금 누가 제일 아슬아슬한지는... 내 게이지 보면 딱 나오지?"),
                };
            case LOSS:
                return new Line[]{
                        luke(byteSeat, "패배 조건은 세 가지입니다." + NL
                                + "① 동일 바이러스 4장 중첩" + NL
                                + "② 8종 바이러스 각 1장씩 수집" + NL
                                + "③ 제출할 손패 고갈" + NL
                                + "한 명이라도 셧다운되면 게임은 즉시 종료됩니다."),
                        bytes(byteSeat, "젠장, 내 격리소에 WannaCry가 벌써 2장이야. 여기서 하나만 더 들어오면 진짜 터진다고!"),
                        luke(lukeSeat, "치명적인 데이터 약점을 스스로 노출했군요. 위험한 상대를 집중 타격하는 것 또한 계산된 보안 전략입니다." + NL
                                + "기본 가이드는 여기까지입니다."),
                };
            case KIT:
                return new Line[]{
                        luke(none, "이제 판세를 변형시키는 '익스플로잇 킷'을 시스템에 적용하겠습니다."),
                        bytes(byteSeat, "오 왔어! 드디어 이 밋밋한 판이 스릴 넘쳐지는 시간이지!"),
                        luke(host::exploitCard, "익스플로잇은 특수 스킬 프로그램입니다." + NL
                                + "격리소에 카드가 " + com.viruspoker.model.Exploit.DRAW_EVERY + "장 쌓일 때마다 1장씩 교부되며, 본인 차례에 카드를 내기 전 1회 실행할 수 있습니다."),
                        luke(host::exploitCard, "테스트용으로 1장씩 부여했습니다. 사용자께 드린 건 '핫픽스'." + NL
                                + "자기 격리소 바이러스 1장을 타인의 격리소로 옮기는 패치 프로그램입니다."),
                        bytes(byteSeat, "나도 받았지! 마침 내 차례니까 선빵 날린다!"),
                };
            case OPP_EXPLOIT_RESULT:
                return new Line[]{
                        // 연출(초상 표정이 생기면): 바이트 화면이 [ALT+F4] 아이콘으로
                        bytes(byteSeat, "특수 코드 '강제종료'! 카드는 안 내고 턴만 너한테 넘긴다! 받아라!"),
                        luke(lukeSeat, "상대가 익스플로잇을 쓰면 화면 로그에 명시됩니다. 데이터 흐름을 보면 다음 수를 읽을 수 있죠." + NL
                                + "사용자 차례입니다. '핫픽스'를 실행하십시오."),
                };
            case MY_EXPLOIT_RESULT:
                return new Line[]{
                        // 연출(초상 표정이 생기면): 바이트 화면에 [WARNING: OVERLOAD] 경고창이 와르르
                        bytes(byteSeat, "...아 잠깐만! WannaCry 3장?! 이건 좀 아픈데?!"),
                        luke(lukeSeat, "익스플로잇을 써도 카드를 내는 페이즈는 끝나지 않습니다. 손패에 WannaCry가 남아있군요." + NL
                                + "바이트에게 '진실'로 제출해보십시오."),
                        // 연출(초상 표정이 생기면): 바이트 화면에 땀방울 픽셀
                        bytes(byteSeat, "이 벼랑 끝 상황에서 진짜라고 넘긴다고?! 내가 그 뻔뻔한 말을 믿을 것 같아?!"),
                };
            case ENDING:
                return new Line[]{
                        // 연출(초상 표정이 생기면): 바이트 화면에 치-익 노이즈, [SYSTEM ERROR]
                        bytes(byteSeat, "...진짜였냐?! 4장 중첩... 젠장, 내 패배다..."),
                        luke(byteSeat, "동일 바이러스 4장 중첩, 바이트 플레이어의 시스템 셧다운입니다. 판이 종료되었습니다."),
                        luke(lukeSeat, "가공되지 않은 '진실'조차 상대의 의심과 만나면 가장 치명적인 무기가 됩니다." + NL
                                + "진실과 거짓의 확률을 교차시키는 것, 그것이 바이러스 포커입니다. 수고하셨습니다."),
                };
            default:
                return null;
        }
    }

    // ---- 진행 ----

    /** 한 장면의 연출이 끝났을 때: 판정·익스플로잇·게임 끝을 보고 다음 단계로 넘어간다. */
    void onFrame(List<GameEvent> events) {
        GameView v = host.view();
        boolean revealed = false, exploited = false;
        for (GameEvent e : events) {
            if (e.kind.equals("CARD_REVEALED")) revealed = true;
            if (e.kind.equals("EXPLOIT_USED")) exploited = true;
        }
        if (v != null && v.phase == Phase.GAME_OVER) {
            if (step != Step.ENDING && step != Step.DONE) enter(Step.ENDING);
        } else if (revealed) {
            if (step == Step.PLAY_TRUTH) enter(Step.TRUTH_RESULT);
            else if (step == Step.PLAY_LIE) enter(Step.LIE_RESULT);
            else if (step == Step.RESPOND_DOUBT) enter(Step.DOUBT_RESULT);
            else if (step == Step.PASS) enter(Step.PASS_RESULT);
        } else if (exploited) {
            if (step == Step.OPP_EXPLOIT) enter(Step.OPP_EXPLOIT_RESULT);
            else if (step == Step.MY_EXPLOIT) enter(Step.MY_EXPLOIT_RESULT);
        }
        refresh();
    }

    private boolean isExplaining() {
        return lines(step) != null || step == Step.DONE;
    }

    private void enter(Step next) {
        step = next;
        line = 0;
        notice = null;
        if (next == Step.KIT) {
            // 익스플로잇 킷 추가: 익스플로잇 칸이 나타나고, 나에게 핫픽스, 바이트에게 강제종료를 쥐여 준다
            host.change(g -> {
                g.enableExploits(Arrays.asList(Exploit.FORCE_QUIT, Exploit.HOTFIX));
                g.giveExploit(ME, Exploit.HOTFIX);
                g.giveExploit(BYTE, Exploit.FORCE_QUIT);
            });
        }
    }

    /** 다음 대사, 마지막 대사였으면 다음 단계로. */
    private void advance() {
        Line[] ls = lines(step);
        if (ls != null && line + 1 < ls.length) {
            line++;
        } else {
            enter(Step.values()[step.ordinal() + 1]);
            if (!isExplaining()) host.resumeBots();
        }
        refresh();
    }

    /** 지금 단계에 맞게 하이라이트와 말풍선을 다시 띄운다. 연출 중이거나 안내창이 떠 있으면 잠시 숨긴다. */
    void refresh() {
        GameView v = host.view();
        if (v == null || host.busy() || host.overlayShowing()) {
            coach.hide();
            return;
        }
        Line[] ls = lines(step);
        if (ls != null) {
            Line l = ls[line];
            coach.show(l.target.get(), l.who, l.text, this::advance);
            return;
        }
        switch (step) {
            case PLAY_TRUTH:
                playStep(v, WANNACRY, WANNACRY, LUKE,
                        "먼저 진실 선언을 테스트합니다. " + WANNACRY.displayName + " 카드를 선택하십시오.",
                        "'진짜' 표시가 붙은 " + WANNACRY.displayName + "를 선택하십시오. 사실대로 선언하는 것입니다.");
                break;
            case PLAY_LIE:
                playStep(v, LIE_CARD, LIE_CLAIM, LUKE,
                        "이번에는 " + LIE_CARD.displayName + " 카드를 선택하십시오.",
                        "실제 데이터는 " + LIE_CARD.displayName + "입니다만, " + LIE_CLAIM.displayName
                                + "로 선언해 저를 속여 보십시오.");
                break;
            case RESPOND_DOUBT:
                if (!v.canRespond()) {
                    coach.hide();
                } else {
                    act(host.doubtButton(), "제가 \"" + v.transfer.claim.displayName + "\"라고 송신했습니다." + NL
                            + "사실 이 선언은 거짓입니다. 거짓이라고 판단되면 '가짜'를 선택하십시오.");
                }
                break;
            case PASS:
                if (v.canRespond() && !v.hasPeeked()) {
                    act(host.passButton(), "이번에는 \"" + v.transfer.claim.displayName + "\"라고 송신했습니다. 진위를 판단할 수 있습니까?" + NL
                            + "확신이 없다면 '넘기기'를 선택하십시오. 카드를 비공개로 확인한 뒤 다른 플레이어에게 넘길 수 있습니다.");
                } else if (v.hasPeeked() && host.pickerShowing()) {
                    act(host.pickerOption(PASS_CARD), "확인 결과 진짜 " + PASS_CARD.displayName + "입니다." + NL
                            + "넘길 때도 선언이 필요합니다. 이번에는 사실대로 " + PASS_CARD.displayName + "로 선언하십시오.");
                } else if (v.hasPeeked()) {
                    act(host.seat(BYTE), "확인을 마쳤다면 바이트에게 넘기십시오. 바이트의 자리를 선택하면 됩니다.");
                } else {
                    coach.hide();
                }
                break;
            case MY_EXPLOIT:
                if (!v.canUseExploit()) {
                    coach.hide();
                } else if (host.pickerShowing()) {
                    act(host.pickerOption(WANNACRY), "이관할 카드를 선택하십시오. 앞서 인수한 " + WANNACRY.displayName + "입니다.");
                } else if (host.exploitTargeting()) {
                    act(host.seat(BYTE), "WannaCry 2장을 보유한 바이트에게 이관하십시오. 바이트의 자리를 선택하면 됩니다.");
                } else {
                    act(host.exploitCard(), "익스플로잇 슬롯의 핫픽스를 누르고 '사용'을 선택하십시오.");
                }
                break;
            case FINAL_PLAY:
                playStep(v, WANNACRY, WANNACRY, BYTE,
                        "남은 " + WANNACRY.displayName + " 카드를 선택하십시오.",
                        "사실대로 " + WANNACRY.displayName + "로 선언하십시오. 바이트의 판정을 지켜보죠.");
                break;
            case DONE:
                coach.hide();
                host.finishTutorial();
                break;
            default:
                coach.hide();
                break;
        }
    }

    /** 카드 주기: 정한 카드 → 받을 사람 자리 → 정한 이름을 차례로 밝힌다. 다른 카드를 골랐으면 그 카드로 돌려보낸다. */
    private void playStep(GameView v, Virus card, Virus claim, int to, String pickCard, String pickClaim) {
        Virus picked = host.selectedVirus();
        if (!v.canPlay()) {
            coach.hide();
        } else if (picked != null && picked != card) {
            act(host.handCard(card), "그 카드가 아닙니다. " + card.displayName + " 카드를 선택하십시오.");
        } else if (host.pickerShowing() && picked != null) {
            act(host.pickerOption(claim), pickClaim);
        } else if (picked != null) {
            act(host.seat(to), to == LUKE ? "그 카드를 저에게 제출하십시오. 제 자리를 선택하면 됩니다."
                    : "그 카드를 바이트에게 제출하십시오. 바이트의 자리를 선택하면 됩니다.");
        } else {
            act(host.handCard(card), pickCard);
        }
    }

    /** 행동 단계 말풍선은 안내역 루크가 말한다. */
    private void act(View target, String message) {
        coach.show(target, LUKE_SAYS, notice != null ? notice : message, null);
    }
}
