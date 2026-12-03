package org.dromara.kgf.biz.service;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;
@Tag("dev")
class PromotionComposerTest {
    @TempDir Path dir;
    @Test void makesTenSecondVideoWithAudioWithoutProvider() throws Exception {
        Path video=dir.resolve("input.mp4"), audio=dir.resolve("input.wav");
        run(List.of("ffmpeg","-v","error","-f","lavfi","-i","color=c=blue:s=192x108:r=24","-t","10","-c:v","libx264","-pix_fmt","yuv420p",video.toString()));
        run(List.of("ffmpeg","-v","error","-f","lavfi","-i","sine=frequency=440:sample_rate=16000","-t","3",audio.toString()));
        var composer = new KgfPromotionComposer(new KgfMediaInspector("ffprobe", "ffmpeg", 30), "ffmpeg");
        byte[] result = composer.compose(Files.readAllBytes(video), Files.readAllBytes(audio), "audio/wav", 0.25);
        Path output=dir.resolve("output.mp4");Files.write(output,result);
        var p=new ProcessBuilder("ffprobe","-v","error","-show_entries","format=duration:stream=codec_type,height","-of","json",output.toString()).start();
        String metadata=new String(p.getInputStream().readAllBytes());assertTrue(p.waitFor(15,TimeUnit.SECONDS));assertEquals(0,p.exitValue());
        var json=org.dromara.kgf.biz.support.CourseJson.mapper().readTree(metadata);
        assertEquals(10.0,json.path("format").path("duration").asDouble(),0.15);
        assertTrue(metadata.contains("audio"));assertTrue(metadata.contains("768"));
        var late = new ProcessBuilder("ffmpeg","-v","error","-ss","8","-i",output.toString(),"-t","1","-map","0:a:0","-ac","1","-ar","16000","-f","s16le","pipe:1").start();
        byte[] pcm = late.getInputStream().readAllBytes(); assertTrue(late.waitFor(15,TimeUnit.SECONDS)); assertEquals(0,late.exitValue());
        long power=0; var buffer=java.nio.ByteBuffer.wrap(pcm).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        while(buffer.remaining()>=2) {long sample=buffer.getShort();power+=sample*sample;}
        assertTrue(pcm.length>0 && power/(pcm.length/2)>100, "短音轨应循环补满，不是只补静音");
    }
    @Test void refusesEmptyOrUnsafeInputs() {
        var c=new KgfPromotionComposer(new KgfMediaInspector("ffprobe", "ffmpeg", 30), "ffmpeg");
        assertThrows(RuntimeException.class,()->c.compose(new byte[0],new byte[]{1},"audio/wav",0.2));
        assertThrows(RuntimeException.class,()->c.compose(new byte[]{1},new byte[]{1},"audio/wav",Double.NaN));
        assertThrows(RuntimeException.class,()->c.compose(new byte[]{1},new byte[]{1},"text/uri-list",0.2));
    }
    private static void run(List<String> args) throws Exception {
        var p=new ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.DISCARD).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        try {assertTrue(p.waitFor(30,TimeUnit.SECONDS));assertEquals(0,p.exitValue());}finally{p.destroyForcibly();}
    }
}
