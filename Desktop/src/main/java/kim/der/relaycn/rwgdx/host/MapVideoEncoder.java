package kim.der.relaycn.rwgdx.host;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/** 使用桌面 JDK 的进程 API，避开原版 Android 编译桩对 Kotlin 的遮蔽。 */
final class MapVideoEncoder implements AutoCloseable {
    private final Path output;
    private final Process encoder;
    private boolean finished;

    MapVideoEncoder(int width, int height, double fps, int bitrateKbps) throws IOException {
        if (!(fps > 0 && fps <= 60) || bitrateKbps < 100 || bitrateKbps > 20000) {
            throw new IllegalArgumentException("无效的视频帧率或码率");
        }
        output = Files.createTempFile("rw-map-", ".mp4");
        try {
            encoder = new ProcessBuilder(
                    System.getenv().getOrDefault("RW_FFMPEG", "ffmpeg"), "-loglevel", "error", "-y",
                    "-f", "rawvideo", "-pix_fmt", "rgba", "-s", width + "x" + height,
                    "-r", Double.toString(fps), "-i", "pipe:0", "-an", "-vf", "pad=ceil(iw/2)*2:ceil(ih/2)*2",
                    "-pix_fmt", "yuv420p", "-c:v", "libx264", "-crf", "24", "-maxrate", bitrateKbps + "k",
                    "-bufsize", bitrateKbps * 2 + "k", "-movflags", "+faststart", output.toString()
            ).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        } catch (IOException error) {
            Files.deleteIfExists(output);
            throw new IOException("无法启动 FFmpeg，请设置 RW_FFMPEG 或检查 PATH", error);
        }
    }

    void write(byte[] rgba) throws IOException {
        encoder.getOutputStream().write(rgba);
    }

    Path finish() throws IOException, InterruptedException {
        encoder.getOutputStream().close();
        if (!encoder.waitFor(30, TimeUnit.SECONDS) || encoder.exitValue() != 0 || Files.size(output) == 0) {
            throw new IOException("FFmpeg 未能完成 MP4 编码");
        }
        finished = true;
        return output;
    }

    @Override public void close() throws IOException {
        if (finished) return;
        encoder.destroyForcibly();
        try {
            encoder.waitFor(5, TimeUnit.SECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        } finally {
            Files.deleteIfExists(output);
        }
    }
}
