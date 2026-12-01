package com.mis.adminbff.client;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AgentOpsSpeechMimeTest {

    @Test
    void blankAndOctetStreamBecomeAudioWebm() {
        assertEquals(MediaType.parseMediaType("audio/webm"), AgentOpsClient.speechPartMediaType(null));
        assertEquals(MediaType.parseMediaType("audio/webm"), AgentOpsClient.speechPartMediaType(""));
        assertEquals(
                MediaType.parseMediaType("audio/webm"),
                AgentOpsClient.speechPartMediaType("application/octet-stream"));
    }

    @Test
    void chromeVideoWebmBecomesAudioWebm() {
        assertEquals(
                MediaType.parseMediaType("audio/webm"),
                AgentOpsClient.speechPartMediaType("video/webm;codecs=opus"));
    }

    @Test
    void keepsAudioWebmWithCodecs() {
        MediaType parsed = AgentOpsClient.speechPartMediaType("audio/webm;codecs=opus");
        assertEquals("audio", parsed.getType());
        assertEquals("webm", parsed.getSubtype());
    }
}
