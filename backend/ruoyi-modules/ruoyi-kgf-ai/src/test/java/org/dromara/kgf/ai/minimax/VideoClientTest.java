package org.dromara.kgf.ai.minimax;

import com.fasterxml.jackson.databind.JsonNode;
import org.dromara.kgf.ai.minimax.StubServer.Reply;
import org.dromara.kgf.ai.minimax.video.VideoRequest;
import org.dromara.kgf.ai.minimax.video.VideoTask;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@Tag("dev")
class VideoClientTest extends ClientTestSupport {

    private VideoClient client;

    @BeforeEach
    void createClient() {
        client = new VideoClient(transport, props, runner);
    }

    @Test
    void createsTextToVideoTaskAndRecordsClipCost() throws IOException {
        stub.on("/v1/video_generation", Reply.json(200,
            "{\"task_id\":\"106916112212032\",\"base_resp\":{\"status_code\":0,\"status_msg\":\"success\"}}"));
        String taskId = client.create(AiCallMeta.scene("test.video"), VideoRequest.text("门店开业宣传短片", 6));
        assertEquals("106916112212032", taskId);
        JsonNode sent = sentBody(0);
        assertEquals("MiniMax-Hailuo-2.3", sent.path("model").asText());
        assertEquals("768P", sent.path("resolution").asText());
        assertEquals(6, sent.path("duration").asInt());
        assertEquals("门店开业宣传短片", sent.path("prompt").asText());
        assertTrue(sent.path("first_frame_image").isMissingNode());
        verify(recorder).success(any(), eq("task_id=106916112212032"), anyLong(), eq(0), eq(6), eq(new BigDecimal("2.0000")));
    }

    @Test
    void imageToVideoSendsFirstFrameAsDataUrl() throws IOException {
        stub.on("/v1/video_generation", Reply.json(200, "{\"task_id\":\"t2\",\"base_resp\":{\"status_code\":0}}"));
        client.create(AiCallMeta.scene("test.video"), VideoRequest.fromImage("讲师挥手", new byte[]{1, 2, 3}, "image/png", 10));
        JsonNode sent = sentBody(0);
        assertEquals("data:image/png;base64,AQID", sent.path("first_frame_image").asText());
        assertEquals(10, sent.path("duration").asInt());
    }

    @Test
    void queryMapsSuccessWithFileIdAndDoesNotRecord() {
        stub.on("/v1/query/video_generation", Reply.json(200,
            "{\"task_id\":\"t3\",\"status\":\"Success\",\"file_id\":\"f3\",\"video_width\":1366,\"video_height\":768,\"base_resp\":{\"status_code\":0}}"));
        VideoTask task = client.query("t3");
        assertTrue(task.finished());
        assertTrue(task.succeeded());
        assertEquals("f3", task.fileId());
        assertEquals("task_id=t3", stub.requests().get(0).query());
        verifyNoInteractions(recorder);
    }

    @Test
    void queryMapsQueueingThenFail() {
        stub.on("/v1/query/video_generation",
            Reply.json(200, "{\"task_id\":\"t4\",\"status\":\"Queueing\",\"base_resp\":{\"status_code\":0}}"),
            Reply.json(200, "{\"task_id\":\"t4\",\"status\":\"Fail\",\"base_resp\":{\"status_code\":0}}"));
        VideoTask first = client.query("t4");
        assertEquals("queued", first.status());
        assertFalse(first.finished());
        VideoTask second = client.query("t4");
        assertEquals("failed", second.status());
        assertTrue(second.finished());
        assertFalse(second.succeeded());
    }

    @Test
    void downloadResolvesFileIdThenFetchesBytes() {
        stub.on("/files/v.mp4", Reply.bytes(new byte[]{0, 0, 0, 24}, "video/mp4"));
        stub.on("/v1/files/retrieve", Reply.json(200, ("{\"file\":{\"file_id\":\"f5\",\"bytes\":4,\"filename\":\"v.mp4\","
            + "\"download_url\":\"%s/files/v.mp4\"},\"base_resp\":{\"status_code\":0}}").formatted(stub.baseUrl())));
        byte[] video = client.download(new VideoTask("t5", "succeeded", "f5", null));
        assertArrayEquals(new byte[]{0, 0, 0, 24}, video);
        assertEquals("file_id=f5", stub.requests().get(0).query());
    }

    @Test
    void idsAreUrlEncodedSoTheyCannotInjectQueryParameters() {
        stub.on("/v1/query/video_generation", Reply.json(200,
            "{\"status\":\"Processing\",\"base_resp\":{\"status_code\":0}}"));
        client.query("t9&file_id=x y");
        assertEquals("task_id=t9%26file_id%3Dx+y", stub.requests().get(0).rawQuery());
    }
}
