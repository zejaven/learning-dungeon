package com.interviewlearning.generation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ModelStampTest {

    @Test
    void replacesTheAliasInYaml() {
        String yaml = "kind: final\norder: 3\naiProvider: claude\naiModel: opus\ntitle:\n  en: |-\n    opus\n";
        assertEquals("kind: final\norder: 3\naiProvider: claude\naiModel: claude-opus-5-5\ntitle:\n  en: |-\n    opus\n",
                ModelStamp.stamp(yaml, "opus", "claude-opus-5-5"));
    }

    @Test
    void replacesTheAliasInJsonAndKeepsCrlf() {
        String json = "{\r\n  \"aiProvider\": \"claude\",\r\n  \"aiModel\": \"opus\",\r\n  \"atoms\": []\r\n}\r\n";
        assertEquals("{\r\n  \"aiProvider\": \"claude\",\r\n  \"aiModel\": \"claude-opus-5-5\",\r\n  \"atoms\": []\r\n}\r\n",
                ModelStamp.stamp(json, "opus", "claude-opus-5-5"));
    }

    @Test
    void leavesAConcreteIdOrALongerNameAlone() {
        String concrete = "aiModel: claude-opus-5\n";
        assertEquals(concrete, ModelStamp.stamp(concrete, "opus", "claude-opus-5-5"));
        String longer = "aiModel: opus-legacy\n";
        assertEquals(longer, ModelStamp.stamp(longer, "opus", "claude-opus-5-5"));
        String quotedYaml = "aiModel: 'opus'\n";
        assertEquals("aiModel: 'claude-opus-5-5'\n", ModelStamp.stamp(quotedYaml, "opus", "claude-opus-5-5"));
    }
}
