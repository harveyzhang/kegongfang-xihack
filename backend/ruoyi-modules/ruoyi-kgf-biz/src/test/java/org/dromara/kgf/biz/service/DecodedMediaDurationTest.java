package org.dromara.kgf.biz.service;

import org.dromara.common.core.exception.ServiceException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

/** 实测 FFmpeg 解码摘要及媒体时间边界，不依赖平台专有的 progress 输出。 */
@Tag("dev")
class DecodedMediaDurationTest {
    @Test void fourSecondPcmIncludesTheFinal1952Samples() {
        assertEquals(4.0, DecodedMediaDuration.seconds("""
            #tb 0: 1/1000
            0, 0, 0, 2048, 4096, 0x00000000
            0, 2048, 2048, 1952, 3904, 0x00000000
            """));
    }

    @Test void oneSecondOpusHasTheSameDurationWithPositiveOrNegativeCodecOffset() {
        assertEquals(1.0, DecodedMediaDuration.seconds("""
            #tb 0: 1/48000
            0, 336, 336, 648, 1296, 0x00000000
            0, 48024, 48024, 312, 624, 0x00000000
            """));
        assertEquals(1.0, DecodedMediaDuration.seconds("""
            #tb 0: 1/48000
            0, -1536, -1536, 648, 1296, 0x00000000
            0, 46152, 46152, 312, 624, 0x00000000
            """));
    }

    @Test void aLongerVideoStillWinsWhenTheFinalReportedPacketIsShortAudio() {
        assertEquals(301.0, DecodedMediaDuration.seconds("""
            #tb 0: 1/1
            #tb 1: 1/48000
            0, 0, 0, 1, 1536, 0xbe00400f
            0, 300, 300, 1, 1536, 0xbe00400f
            1, 0, 0, 480000, 960000, 0x00000000
            """));
    }

    @Test void aLongerAudioStreamAndTimestampGapsCannotBeHiddenBySummingPacketLengths() {
        assertEquals(601.0, DecodedMediaDuration.seconds("""
            #tb 0: 1/25
            #tb 1: 1/1000
            0, 0, 0, 25, 1536, 0xbe00400f
            1, 0, 0, 1000, 2000, 0x00000000
            1, 600000, 600000, 1000, 2000, 0x00000000
            """));
    }

    @Test void fractionalOverflowIsNotRoundedDownToTheFiveMinuteLimit() {
        String first = "#tb 0: 1/1000\n0, 0, 0, 1000, 2000, 0x00000000\n";
        assertEquals(300.0, DecodedMediaDuration.seconds(first + "0, 299999, 299999, 1, 2, 0x00000000\n"));
        assertTrue(DecodedMediaDuration.seconds(first + "0, 299999, 299999, 2, 4, 0x00000000\n") > 300);
    }

    @Test void aDeclaredVideoStreamWithoutAnyDecodedPacketCannotBorrowAudioEvidence() {
        assertThrows(ServiceException.class, () -> DecodedMediaDuration.seconds("""
            #tb 0: 1/1
            #tb 1: 1/48000
            1, 0, 0, 480000, 960000, 0x00000000
            """));
    }

    @ParameterizedTest
    @ValueSource(strings = {"N/A", "", "0", "-1", "9223372036854775807"})
    void missingInvalidOrOverflowingFinalDurationFailsClosed(String duration) {
        assertThrows(ServiceException.class, () -> DecodedMediaDuration.seconds(
            "#tb 0: 1/1000\n0, 0, 0, 1000, 2000, 0x00000000\n0, 299000, 299000, " + duration + ", 2, 0x00000000\n"));
    }
}
