package com.danmuji.dactyl.agent;

/**
 * 승인 카드에 그대로 표시할 내용 — 순수 자바.
 */
public final class ApprovalCard {

    /** 예: "결제 직전 확인" */
    public final String title;
    /** 예: "돈 · 결제" */
    public final String badge;
    /** 예: "결제하기 버튼을 누른다\n명령: …" */
    public final String body;
    /** 예: "위험 라벨 money · 규칙: 항상 확인" */
    public final String rule;
    /** money / security / delete / send / change / null */
    public final String risk;

    public ApprovalCard(String title, String badge, String body, String rule, String risk) {
        this.title = title == null ? "확인 필요" : title;
        this.badge = badge == null ? "확인" : badge;
        this.body = body == null ? "" : body;
        this.rule = rule == null ? "" : rule;
        this.risk = risk;
    }
}
