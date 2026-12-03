package org.dromara.kgf.ai.openainext;

import org.dromara.kgf.ai.minimax.AiApiException;
import org.dromara.kgf.ai.minimax.video.VideoRequest;
import org.dromara.kgf.ai.minimax.video.VideoTask;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Tag("dev")
class SeedanceVideoClientTest extends OpenAiNextClientTestSupport {
    @Test void createsTextTaskWithRatioAndAudio() throws Exception {
        json(SeedanceVideoClient.PATH, 200, "{\"id\":\"task-1\"}");
        var client = new SeedanceVideoClient(transport, props, runner);
        assertEquals("task-1", client.create(AiCallMeta.scene("test.next.video"), VideoRequest.text("课堂", 5)));
        assertEquals("doubao-seedance-2-5-260628", body(0).path("model").asText());
        assertEquals("16:9", body(0).path("ratio").asText()); assertEquals("720p", body(0).path("resolution").asText());
        assertEquals("课堂", body(0).path("content").path(0).path("text").asText());
        assertTrue(body(0).path("generate_audio").asBoolean());
        verify(recorder).success(any(), any(), anyLong(), eq(0), eq(5), eq(new BigDecimal("5.0000")));
    }
    @Test void firstFrameUsesAdaptiveRatio() throws Exception {
        json(SeedanceVideoClient.PATH, 200, "{\"id\":\"task-2\"}");
        new SeedanceVideoClient(transport, props, runner).create(AiCallMeta.scene("test.next.i2v"), VideoRequest.fromImage("课堂", new byte[]{1,2}, "image/png", 5));
        assertEquals("adaptive", body(0).path("ratio").asText());
        assertEquals("first_frame", body(0).path("content").path(1).path("role").asText());
        assertEquals("data:image/png;base64,AQI=", body(0).path("content").path(1).path("image_url").path("url").asText());
    }
    @Test void queryMapsStatesWithoutRecordingPaidCalls() {
        var client = new SeedanceVideoClient(transport, props, runner);
        for (String state : new String[]{"queued", "running", "succeeded", "failed", "cancelled", "expired"}) {
            json(SeedanceVideoClient.PATH + "/task-1", 200, "{\"status\":\""+state+"\",\"content\":{\"video_url\":\""+base()+"/movie\"}}");
            var result = client.query("task-1");
            assertEquals(java.util.Set.of("failed","cancelled","expired").contains(state) ? "failed" : state, result.status());
            if (state.equals("succeeded")) assertEquals(base()+"/movie", result.fileId());
        }
        verifyNoInteractions(recorder);
    }
    @Test void downloadRequeriesTaskAndIgnoresInjectedFileUrl() {
        json(SeedanceVideoClient.PATH + "/task-1", 200, "{\"status\":\"succeeded\",\"content\":{\"video_url\":\""+base()+"/movie\"}}");
        bytes("/movie", 200, new byte[]{1,2,3}, "video/mp4");
        var result = new SeedanceVideoClient(transport, props, runner).download(new VideoTask("task-1", "succeeded", "http://169.254.169.254/injected", null));
        assertArrayEquals(new byte[]{1,2,3}, result); assertEquals("/movie", requests.get(1).path()); assertNull(requests.get(1).authorization());
    }
    @Test void taskFailureDoesNotRetryCreateAndUnknownStateFailsClosed() {
        json(SeedanceVideoClient.PATH, 503, "{\"error\":{\"message\":\"upstream failed\"}}");
        var client = new SeedanceVideoClient(transport, props, runner);
        assertThrows(AiApiException.class, () -> client.create(AiCallMeta.scene("test.next.fail"), VideoRequest.text("课堂",5)));
        assertEquals(1, requests.size());
        json(SeedanceVideoClient.PATH+"/task-1",200,"{\"status\":\"future_state\"}");
        assertEquals("UNKNOWN_STATUS", assertThrows(AiApiException.class, () -> client.query("task-1")).getCode());
    }
    @Test void responseCannotSwapTheRequestedTaskIdentity() {
        json(SeedanceVideoClient.PATH+"/task-1",200,"{\"id\":\"another-task\",\"status\":\"succeeded\",\"content\":{\"video_url\":\""+base()+"/movie\"}}");
        assertEquals("TASK_MISMATCH", assertThrows(AiApiException.class, () -> new SeedanceVideoClient(transport,props,runner).query("task-1")).getCode());
        assertEquals(1,requests.size());
    }
}
