package com.aicard.entitlement.enums;

import lombok.Getter;

/**
 * Stable feature dictionary for capabilities with tier, quota, retention, or billing differences.
 * Concrete limits (e.g. 3/day, 30 days, 30 credits) are resolved dynamically by the engine.
 */
@Getter
public enum CardEntitlementFeature {

    AUDIO_TRANSCRIPTION("audio_transcription", "Audio Transcription"),
    MEETING_SUMMARY("meeting_summary", "Meeting Summary"),
    ASK_AI("ask_ai", "Ask AI"),
    DEEP_RESEARCH("deep_research", "Deep Research"),
    DIGITAL_CARD_CREATE("digital_card_create", "Create Digital Business Card"),
    CARD_THEME_VIP("card_theme_vip", "VIP Card Theme"),
    AI_CARD_GENERATE("ai_card_generate", "AI Auto-Generate Card"),
    SUMMARY_RETENTION("summary_retention", "Summary & Daily Review Retention"),
    TODO_EXTRACT("todo_extract", "Action Item Extraction"),
    FLASH_NOTE("flash_note", "Flash Note"),
    MINDMAP_EXPORT("mindmap_export", "Mindmap Export");

    private final String code;
    private final String desc;

    CardEntitlementFeature(String code, String desc) {
        this.code = code;
        this.desc = desc;
    }
}
