package com.digi.video.generation.util;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Slf4j
@Component
public class VideoStitcherUtil {

    private static final int MAX_FILTER_BATCH_SIZE = 10;

    private record ClipInfo(
            int width,
            int height,
            double fps,
            double videoDuration,
            double audioDuration,
            boolean hasAudio
    ) {}

    /**
     - Extracts the last clean frame of a video clip for Image-to-Video (I2V) character locking.
     - Drains FFmpeg stdout/stderr cleanly so processes never hang, with a fallback timestamp for short clips.
     */
    public Path extractLastFrame(Path mp4File, Path outputPng) throws IOException, InterruptedException {
        boolean ok = tryExtractFrame(mp4File, outputPng, "-0.2");
        if (!ok || !Files.exists(outputPng) || Files.size(outputPng) == 0) {
            log.warn("Primary last-frame extract (-0.2s) failed for {}, retrying at -0.5s", mp4File.getFileName());
            ok = tryExtractFrame(mp4File, outputPng, "-0.5");
        }
        if (!ok || !Files.exists(outputPng) || Files.size(outputPng) == 0) {
            throw new RuntimeException("FFmpeg failed extracting last frame from " + mp4File);
        }
        return outputPng;
    }

    private boolean tryExtractFrame(Path mp4File, Path outputPng, String sseofOffset) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(
                "ffmpeg", "-y",
                "-sseof", sseofOffset,
                "-i", mp4File.toAbsolutePath().toString(),
                "-update", "1",
                "-frames:v", "1",
                "-q:v", "2",
                outputPng.toAbsolutePath().toString()
        );
        int exit = runAndDrain(pb, "extractLastFrame(" + sseofOffset + ")");
        return exit == 0;
    }

    /**
     - Multi-scene clip stitching with strict per-clip A/V sync:
     - 1. Primary: filter_complex concat that normalizes CFR/resolution and trims/pads each clip's audio
     -    to its exact video duration (preventing cumulative A/V drift across AI-generated clips).
     -    Automatically chunks in batches of 10 for long videos to keep memory usage bounded.
     - 2. Fallback: concat demuxer with ultrafast re-encode if filter_complex/ffprobe fails.
     */
    public Path concatenateClipsFast(List<Path> clips, Path workDir, Path outputMp4) throws IOException, InterruptedException {
        if (clips == null || clips.isEmpty()) {
            throw new IllegalArgumentException("At least one clip is required for stitching.");
        }
        if (clips.size() == 1) {
            Files.copy(clips.get(0), outputMp4, StandardCopyOption.REPLACE_EXISTING);
            return outputMp4;
        }

        long startMs = System.currentTimeMillis();
        try {
            List<Path> currentLevel = clips;
            int pass = 1;

            while (currentLevel.size() > MAX_FILTER_BATCH_SIZE) {
                List<Path> nextLevel = new ArrayList<>();
                int chunkIdx = 0;
                for (int i = 0; i < currentLevel.size(); i += MAX_FILTER_BATCH_SIZE) {
                    int end = Math.min(currentLevel.size(), i + MAX_FILTER_BATCH_SIZE);
                    List<Path> batch = currentLevel.subList(i, end);
                    if (batch.size() == 1) {
                        nextLevel.add(batch.get(0));
                    } else {
                        Path chunkOut = workDir.resolve("sync_chunk_p" + pass + "_" + chunkIdx + ".mp4");
                        stitchBatchSynced(batch, chunkOut);
                        nextLevel.add(chunkOut);
                    }
                    chunkIdx++;
                }
                currentLevel = nextLevel;
                pass++;
            }

            stitchBatchSynced(currentLevel, outputMp4);
            log.info("FFmpeg A/V-synced filter concat stitched {} clips into {} in {} ms",
                    clips.size(), outputMp4.getFileName(), System.currentTimeMillis() - startMs);
            return outputMp4;
        } catch (Exception ex) {
            log.warn("FFmpeg A/V-synced concat failed for {} clips ({}); falling back to concat demuxer re-encode",
                    clips.size(), ex.getMessage());
            return fallbackConcatDemuxer(clips, workDir, outputMp4);
        }
    }

    private void stitchBatchSynced(List<Path> batchClips, Path outputMp4) throws IOException, InterruptedException {
        List<ClipInfo> infos = new ArrayList<>(batchClips.size());
        int targetW = 0;
        int targetH = 0;
        double targetFps = 0;

        for (int i = 0; i < batchClips.size(); i++) {
            ClipInfo info = probeClip(batchClips.get(i));
            infos.add(info);
            if (targetW == 0 && info.width() > 0 && info.height() > 0) {
                targetW = makeEven(info.width());
                targetH = makeEven(info.height());
            }
            if (targetFps <= 0 && info.fps() > 0) {
                targetFps = info.fps();
            }
            if (info.hasAudio() && info.videoDuration() > 0 && info.audioDuration() > 0
                    && Math.abs(info.videoDuration() - info.audioDuration()) > 0.15) {
                log.info("Detected A/V duration mismatch in {} (video={}s, audio={}s); normalizing audio to video length",
                        batchClips.get(i).getFileName(),
                        String.format(Locale.US, "%.3f", info.videoDuration()),
                        String.format(Locale.US, "%.3f", info.audioDuration()));
            }
        }

        if (targetW <= 0 || targetH <= 0) {
            targetW = 854;
            targetH = 480;
        }
        if (targetFps <= 0 || targetFps > 120) {
            targetFps = 24.0;
        }
        String fpsStr = String.format(Locale.US, "%.3f", targetFps);

        List<String> cmd = new ArrayList<>();
        cmd.add("ffmpeg");
        cmd.add("-y");
        for (Path clip : batchClips) {
            cmd.add("-i");
            cmd.add(clip.toAbsolutePath().toString());
        }

        StringBuilder filter = new StringBuilder();
        StringBuilder concatInputs = new StringBuilder();

        for (int i = 0; i < batchClips.size(); i++) {
            ClipInfo info = infos.get(i);
            filter.append("[").append(i).append(":v]")
                    .append("fps=").append(fpsStr)
                    .append(",scale=").append(targetW).append(":").append(targetH)
                    .append(":force_original_aspect_ratio=decrease")
                    .append(",pad=").append(targetW).append(":").append(targetH).append(":(ow-iw)/2:(oh-ih)/2")
                    .append(",setsar=1,format=yuv420p,setpts=PTS-STARTPTS[v").append(i).append("];");

            double dur = info.videoDuration();
            if (info.hasAudio()) {
                filter.append("[").append(i).append(":a]")
                        .append("aformat=sample_fmts=fltp:sample_rates=44100:channel_layouts=stereo")
                        .append(",aresample=44100:async=1,asetpts=PTS-STARTPTS");
                if (dur > 0) {
                    String durStr = String.format(Locale.US, "%.6f", dur);
                    filter.append(",apad=whole_dur=").append(durStr)
                            .append(",atrim=start=0:duration=").append(durStr)
                            .append(",asetpts=PTS-STARTPTS");
                }
                filter.append("[a").append(i).append("];");
            } else {
                String durStr = String.format(Locale.US, "%.6f", dur > 0 ? dur : 5.0);
                filter.append("anullsrc=channel_layout=stereo:sample_rate=44100")
                        .append(",atrim=start=0:duration=").append(durStr)
                        .append(",asetpts=PTS-STARTPTS[a").append(i).append("];");
            }

            concatInputs.append("[v").append(i).append("][a").append(i).append("]");
        }

        filter.append(concatInputs)
                .append("concat=n=").append(batchClips.size()).append(":v=1:a=1[outv][outa]");

        cmd.add("-filter_complex");
        cmd.add(filter.toString());
        cmd.add("-map");
        cmd.add("[outv]");
        cmd.add("-map");
        cmd.add("[outa]");
        cmd.add("-c:v");
        cmd.add("libx264");
        cmd.add("-preset");
        cmd.add("veryfast");
        cmd.add("-crf");
        cmd.add("20");
        cmd.add("-pix_fmt");
        cmd.add("yuv420p");
        cmd.add("-c:a");
        cmd.add("aac");
        cmd.add("-b:a");
        cmd.add("192k");
        cmd.add("-ar");
        cmd.add("44100");
        cmd.add("-ac");
        cmd.add("2");
        cmd.add("-movflags");
        cmd.add("+faststart");
        cmd.add(outputMp4.toAbsolutePath().toString());

        int exit = runAndDrain(new ProcessBuilder(cmd), "concat-synced(" + batchClips.size() + ")");
        if (exit != 0 || !Files.exists(outputMp4) || Files.size(outputMp4) == 0) {
            throw new RuntimeException("FFmpeg synced concat failed (exit code " + exit + ")");
        }
    }

    private Path fallbackConcatDemuxer(List<Path> clips, Path workDir, Path outputMp4) throws IOException, InterruptedException {
        Path listFile = workDir.resolve("concat.txt");
        List<String> lines = clips.stream()
                .map(p -> "file '" + p.toAbsolutePath().toString().replace("'", "'\\''") + "'")
                .toList();
        Files.write(listFile, lines, StandardCharsets.UTF_8);

        long fallbackStart = System.currentTimeMillis();
        ProcessBuilder ultrafastEncode = new ProcessBuilder(
                "ffmpeg", "-y",
                "-f", "concat",
                "-safe", "0",
                "-i", listFile.toAbsolutePath().toString(),
                "-c:v", "libx264",
                "-preset", "ultrafast",
                "-crf", "22",
                "-c:a", "aac",
                "-ar", "44100",
                "-ac", "2",
                "-movflags", "+faststart",
                outputMp4.toAbsolutePath().toString()
        );

        int encodeExit = runAndDrain(ultrafastEncode, "concat-ultrafast");
        if (encodeExit != 0 || !Files.exists(outputMp4) || Files.size(outputMp4) == 0) {
            throw new RuntimeException("FFmpeg failed concatenating video clips (exit code " + encodeExit + ")");
        }

        log.info("FFmpeg ultrafast re-encode stitched {} clips into {} in {} ms",
                clips.size(), outputMp4.getFileName(), System.currentTimeMillis() - fallbackStart);
        return outputMp4;
    }

    private ClipInfo probeClip(Path clip) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(
                "ffprobe", "-v", "error",
                "-show_entries", "stream=codec_type,width,height,r_frame_rate,duration:format=duration",
                "-of", "default=noprint_wrappers=0",
                clip.toAbsolutePath().toString()
        );
        String out = runAndCapture(pb, "ffprobe(" + clip.getFileName() + ")");

        int width = 0;
        int height = 0;
        double fps = 0;
        double videoDur = 0;
        double audioDur = 0;
        double formatDur = 0;
        boolean hasAudio = false;

        boolean inStream = false;
        boolean inFormat = false;
        String codecType = "";
        int sWidth = 0;
        int sHeight = 0;
        double sFps = 0;
        double sDur = 0;

        for (String rawLine : out.split("\\R")) {
            String line = rawLine.trim();
            if (line.equals("[STREAM]")) {
                inStream = true;
                codecType = "";
                sWidth = 0;
                sHeight = 0;
                sFps = 0;
                sDur = 0;
            } else if (line.equals("[/STREAM]")) {
                if ("video".equals(codecType) && width == 0) {
                    width = sWidth;
                    height = sHeight;
                    fps = sFps;
                    videoDur = sDur;
                } else if ("audio".equals(codecType)) {
                    hasAudio = true;
                    if (audioDur <= 0) {
                        audioDur = sDur;
                    }
                }
                inStream = false;
            } else if (line.equals("[FORMAT]")) {
                inFormat = true;
            } else if (line.equals("[/FORMAT]")) {
                inFormat = false;
            } else if (inStream) {
                if (line.startsWith("codec_type=")) codecType = line.substring("codec_type=".length()).trim();
                else if (line.startsWith("width=")) sWidth = parseIntSafe(line.substring("width=".length()));
                else if (line.startsWith("height=")) sHeight = parseIntSafe(line.substring("height=".length()));
                else if (line.startsWith("r_frame_rate=")) sFps = parseFps(line.substring("r_frame_rate=".length()));
                else if (line.startsWith("duration=")) sDur = parseDoubleSafe(line.substring("duration=".length()));
            } else if (inFormat) {
                if (line.startsWith("duration=")) formatDur = parseDoubleSafe(line.substring("duration=".length()));
            }
        }

        double effectiveVideoDur = videoDur > 0 ? videoDur : formatDur;
        return new ClipInfo(width, height, fps, effectiveVideoDur, audioDur, hasAudio);
    }

    private int makeEven(int value) {
        return (value % 2 == 0) ? value : value - 1;
    }

    private int parseIntSafe(String raw) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private double parseDoubleSafe(String raw) {
        try {
            double val = Double.parseDouble(raw.trim());
            return (Double.isFinite(val) && val > 0) ? val : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private double parseFps(String raw) {
        try {
            String trimmed = raw.trim();
            if (trimmed.contains("/")) {
                String[] parts = trimmed.split("/");
                double num = Double.parseDouble(parts[0]);
                double den = Double.parseDouble(parts[1]);
                if (den > 0) {
                    double rate = num / den;
                    return (Double.isFinite(rate) && rate > 0 && rate <= 120) ? rate : 0;
                }
                return 0;
            }
            double rate = Double.parseDouble(trimmed);
            return (Double.isFinite(rate) && rate > 0 && rate <= 120) ? rate : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private String runAndCapture(ProcessBuilder pb, String stepName) throws IOException, InterruptedException {
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        if (exitCode != 0) {
            String snippet = output.length() > 1500 ? output.substring(output.length() - 1500) : output;
            throw new RuntimeException("Process " + stepName + " failed (exit " + exitCode + "): " + snippet);
        }
        return output;
    }

    private int runAndDrain(ProcessBuilder pb, String stepName) throws IOException, InterruptedException {
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        if (exitCode != 0) {
            String snippet = output.length() > 1500 ? output.substring(output.length() - 1500) : output;
            log.error("FFmpeg {} failed (exit {}): {}", stepName, exitCode, snippet);
        }
        return exitCode;
    }
}