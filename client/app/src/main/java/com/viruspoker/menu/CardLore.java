package com.viruspoker.menu;

import com.viruspoker.engine.LocalGame;
import com.viruspoker.model.Exploit;
import com.viruspoker.model.Virus;

/** 카드 도감 문구: 카드 이름의 원래 이야기(테마 배경)와 게임 속 쓰임. */
final class CardLore {
    private CardLore() {
    }

    /** 바이러스 카드의 바탕이 된 실제 악성코드·인터넷 괴담 이야기. */
    static String story(Virus v) {
        switch (v) {
            case ILOVEYOU:
                return "2000년 필리핀에서 퍼진 이메일 웜. 'ILOVEYOU'라는 제목의 러브레터 첨부파일을 열면 "
                        + "주소록의 모든 사람에게 자신을 다시 보내고, 사진·문서 파일을 덮어썼다. "
                        + "며칠 만에 전 세계 수천만 대가 감염됐다.";
            case MEMZ:
                return "2016년 악성코드 시연 영상을 위해 만들어진 트로이 목마. 화면을 일그러뜨리고 "
                        + "엉뚱한 검색창과 경고창을 마구 띄우며 놀다가, 끄거나 재부팅하면 "
                        + "부팅 영역을 덮어써 컴퓨터를 다시 켤 수 없게 만든다.";
            case BEN_DROWNED:
                return "2010년 인터넷에 연재된 괴담. 중고로 산 게임 카트리지 속에 물에 빠져 죽은 소년 "
                        + "'벤'이 깃들어, 게임 화면과 저장 파일을 기괴하게 바꿔 놓는다는 이야기다. "
                        + "진짜 바이러스는 아니지만 '저주받은 파일'의 대명사가 됐다.";
            case YOU_ARE_AN_IDIOT:
                return "2000년대 초 유행한 장난 웹 페이지. \"you are an idiot!\" 노래와 함께 "
                        + "웃는 얼굴 창이 화면을 튀어 다니고, 창을 닫으려 할수록 더 늘어난다. "
                        + "파괴력은 없지만 짜증 나게 만드는 데는 일등이었다.";
            case WANNACRY:
                return "2017년 전 세계를 덮친 랜섬웨어. 윈도우 네트워크 취약점을 타고 스스로 퍼지며 "
                        + "파일을 잠그고 비트코인 몸값을 요구했다. 150여 개 나라의 병원·공장·"
                        + "철도가 한꺼번에 멈춰 섰다.";
            case BONZI_BUDDY:
                return "1999년 등장한 보라색 고릴라 데스크톱 도우미. 말을 걸고 노래를 불러 주는 "
                        + "친구인 척했지만, 뒤에서는 광고를 띄우고 사용 정보를 모으던 "
                        + "애드웨어로 악명을 떨쳤다.";
            case CIH:
                return "1998년 대만에서 만들어진 바이러스. 4월 26일이 되면 깨어나 하드디스크를 "
                        + "덮어쓰고, 일부 컴퓨터는 메인보드 BIOS까지 지워 아예 켜지지 않게 만들었다. "
                        + "발동일이 체르노빌 사고일과 같아 '체르노빌'이라는 별명이 붙었다.";
            case NO_ESCAPE:
                return "악성코드 시연 영상으로 알려진 파괴형 트로이 목마. 실행하면 화면을 "
                        + "'탈출구는 없다'는 문구와 기괴한 이미지로 뒤덮고, 시스템을 망가뜨려 "
                        + "이름 그대로 빠져나갈 길을 막아 버린다.";
            default:
                return "";
        }
    }

    /** 카드마다 다른 한두 줄: 별명, 피해 규모, 눈에 띄는 특징. */
    static String trait(Virus v) {
        switch (v) {
            case ILOVEYOU:
                return "· 하루 만에 약 4,500만 대 감염\n· 피해액 수십억 달러 규모로 추정";
            case MEMZ:
                return "· 별명: 냥캣 바이러스\n· 마지막엔 부팅 화면에 냥캣만 남는다";
            case BEN_DROWNED:
                return "· 별명: BEN Drowned\n· 영상·게임으로 2차 창작이 쏟아진 괴담";
            case YOU_ARE_AN_IDIOT:
                return "· 파괴력 0, 짜증 100\n· 끄려 할수록 창이 늘어나는 팝업의 원조";
            case WANNACRY:
                return "· 피해액 최대 약 40억 달러 추정\n· 숨겨진 '킬 스위치' 주소가 발견돼 확산이 멈췄다";
            case BONZI_BUDDY:
                return "· 별명: 보라 고릴라\n· 어린이 정보 수집 문제로 벌금을 물었다";
            case CIH:
                return "· 별명: 체르노빌\n· BIOS까지 지운 바이러스로 악명";
            case NO_ESCAPE:
                return "· 이름 그대로 '탈출 불가'를 연출\n· 화면을 기괴한 이미지로 뒤덮는다";
            default:
                return "";
        }
    }

    /** 바이러스 카드는 모두 효과 없는 기본 카드라 쓰임이 같다 — 한 줄로만. */
    static String virusRule() {
        return "효과 없는 기본 카드 · 같은 종류 " + LocalGame.SAME_VIRUS_LIMIT
                + "장, 또는 8종을 1장씩 다 모으면 패배";
    }

    /** 익스플로잇 이름에 담긴 보안·컴퓨터 용어 이야기. */
    static String story(Exploit e) {
        switch (e) {
            case FORCE_QUIT:
                return "응답 없는 프로그램을 작업 관리자에서 끝내 버리는 최후의 수단. "
                        + "저장 안 한 건 날아가도, 일단 멈춘 화면부터 벗어나고 본다.";
            case CAPTCHA:
                return "사람인지 봇인지 가려내려고 비뚤어진 글자를 읽게 하거나 신호등 사진을 고르게 하는 시험. "
                        + "통과하기 전까지는 다른 길로 빠질 수 없다.";
            case HOTFIX:
                return "서비스를 멈추지 않고 급하게 덮어씌우는 긴급 패치. "
                        + "문제를 뿌리째 고친다기보다는, 일단 내 쪽에서 치워 버리는 응급 처치다.";
            case SYSTEM_RESTORE:
                return "윈도우를 문제가 생기기 전 시점으로 되돌리는 기능. "
                        + "망가진 걸 되살려 주지만, 무엇이 되돌아올지는 열어 봐야 안다.";
            case P2P_SHARE:
                return "중앙 서버 없이 사용자끼리 파일을 직접 주고받는 공유망. "
                        + "출처 모를 파일이 마구 섞여 돌던 시절, 바이러스가 가장 좋아한 통로였다.";
            case FIREWALL:
                return "드나드는 연결을 검사해 수상한 것을 막아 내는 보안 벽. "
                        + "벽이 세워진 집은 누가 봐도 티가 나서, 공격자들이 다른 집을 노리게 된다.";
            default:
                return "";
        }
    }

    /** 익스플로잇 사용 조건: 짧은 줄 여러 개. 카드별 조건이 먼저, 공통 조건이 뒤. */
    static String exploitNote(Exploit e) {
        // 설명 칸 한 줄(약 22자)에 맞춰 짧게, 카드별 조건까지 합쳐 최대 3줄 (설명 패널에서 넘치지 않게)
        String common = "· 격리소 " + Exploit.DRAW_EVERY + "장마다 1장 (최대 " + Exploit.MAX_HELD + "장)\n"
                + "· 내 턴에 1장 · 판마다 일부만 등장";
        switch (e) {
            case FORCE_QUIT:
                return "· 턴 시작 때 손패 0장이면 패배\n" + common;
            case CAPTCHA:
                return "· 받은 사람은 넘기기 불가\n" + common;
            case FIREWALL:
                return "· 1번 발동하면 소멸 · 2인 판 제외\n" + common;
            default:
                return common;
        }
    }
}
