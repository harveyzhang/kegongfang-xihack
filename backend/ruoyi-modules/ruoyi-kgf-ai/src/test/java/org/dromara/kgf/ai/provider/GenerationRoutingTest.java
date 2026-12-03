package org.dromara.kgf.ai.provider;

import org.dromara.kgf.ai.minimax.ImageClient;
import org.dromara.kgf.ai.minimax.VideoClient;
import org.dromara.kgf.ai.minimax.image.ImageRequest;
import org.dromara.kgf.ai.minimax.image.ImageResult;
import org.dromara.kgf.ai.minimax.video.VideoRequest;
import org.dromara.kgf.ai.minimax.video.VideoTask;
import org.dromara.kgf.ai.openainext.OpenAiImageClient;
import org.dromara.kgf.ai.openainext.SeedanceVideoClient;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@Tag("dev")
class GenerationRoutingTest {
    private final AiProviderProperties props = new AiProviderProperties();
    private final ImageClient image = mock(ImageClient.class);
    private final OpenAiImageClient next = mock(OpenAiImageClient.class);
    private final VideoClient video = mock(VideoClient.class);
    private final SeedanceVideoClient seedance = mock(SeedanceVideoClient.class);
    private final AiCallMeta meta = AiCallMeta.scene("routing.test");

    @Test void defaultsToMiniMax() {
        var expected = new ImageResult(List.of(new byte[]{1}), 0); when(image.generate(any(), any())).thenReturn(expected);
        when(video.create(any(), any())).thenReturn("task-a");
        assertSame(expected, new ImageGeneration(props, image, next).generate(meta, ImageRequest.of("图", "1:1")));
        assertEquals("minimax:task-a", new VideoGeneration(props, video, seedance).create(meta, VideoRequest.text("片",6)));
        verifyNoInteractions(next, seedance);
    }
    @Test void changingConfigCannotRerouteExistingJobsAndLegacyRefsRemainMiniMax() {
        var facade = new VideoGeneration(props, video, seedance);
        props.setImage("openai-next"); props.setVideo("openai-next");
        when(seedance.create(any(), any())).thenReturn("task-b");
        when(seedance.query("task-b")).thenReturn(new VideoTask("task-b","succeeded","upstream-url",null));
        when(seedance.download(any())).thenReturn(new byte[]{2});
        when(video.query("old-task")).thenReturn(new VideoTask("old-task","succeeded","file",null));
        when(video.download(any())).thenReturn(new byte[]{1});
        assertEquals("seedance:task-b", facade.create(meta, VideoRequest.text("片",5)));
        new ImageGeneration(props,image,next).generate(meta,ImageRequest.of("图","1:1")); verify(next).generate(any(),any());
        props.setVideo("minimax");
        var task = facade.query("seedance:task-b"); assertEquals("seedance:task-b",task.taskId());
        assertArrayEquals(new byte[]{2},facade.download(task));
        props.setVideo("openai-next");
        assertEquals("old-task",facade.query("old-task").taskId());
        assertArrayEquals(new byte[]{1},facade.download(facade.query("minimax:old-task")));
    }
    @Test void invalidProviderOrPrefixCannotSilentlyFallback() {
        props.setImage("typo"); props.setVideo("typo");
        assertThrows(IllegalArgumentException.class, () -> new ImageGeneration(props,image,next).generate(meta,ImageRequest.of("图","1:1")));
        var facade = new VideoGeneration(props,video,seedance);
        assertThrows(IllegalArgumentException.class, () -> facade.create(meta,VideoRequest.text("片",5)));
        assertThrows(IllegalArgumentException.class, () -> facade.query("http://injected"));
        verifyNoInteractions(image,next,video,seedance);
    }
}
