package org.dromara.kgf.biz.service;

import org.dromara.common.core.exception.ServiceException;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** 读取完整解码的 framecrc 包区间，包含末包 duration，不采用 null muxer 的版本相关进度值。 */
final class DecodedMediaDuration {
    private DecodedMediaDuration() { }

    private record TimeBase(long numerator, long denominator) {
        BigDecimal seconds(long ticks) {
            return BigDecimal.valueOf(ticks).multiply(BigDecimal.valueOf(numerator))
                .divide(BigDecimal.valueOf(denominator), MathContext.DECIMAL128);
        }
    }

    static double seconds(String output) {
        Map<Integer, TimeBase> timeBases = new HashMap<>();
        Set<Integer> decodedStreams = new HashSet<>();
        BigDecimal first = null;
        BigDecimal end = null;
        try {
            for (String raw : output.split("\\R")) {
                String line = raw.trim();
                if (line.startsWith("#tb ")) {
                    String[] entry = line.substring(4).split(":", 2);
                    String[] ratio = entry[1].trim().split("/", 2);
                    int stream = Integer.parseInt(entry[0].trim());
                    long numerator = Long.parseLong(ratio[0].trim());
                    long denominator = Long.parseLong(ratio[1].trim());
                    if (stream < 0 || numerator <= 0 || denominator <= 0) throw new IllegalArgumentException();
                    TimeBase base = new TimeBase(numerator, denominator);
                    TimeBase previous = timeBases.putIfAbsent(stream, base);
                    if (previous != null && !previous.equals(base)) throw new IllegalArgumentException();
                } else if (!line.isBlank() && !line.startsWith("#")) {
                    String[] packet = line.split(",", 6);
                    if (packet.length < 6) throw new IllegalArgumentException();
                    int stream = Integer.parseInt(packet[0].trim());
                    TimeBase base = timeBases.get(stream);
                    long pts = Long.parseLong(packet[2].trim());
                    long duration = Long.parseLong(packet[3].trim());
                    if (base == null || duration <= 0) throw new IllegalArgumentException();
                    BigDecimal start = base.seconds(pts);
                    BigDecimal stop = base.seconds(Math.addExact(pts, duration));
                    first = first == null ? start : first.min(start);
                    end = end == null ? stop : end.max(stop);
                    decodedStreams.add(stream);
                }
            }
            if (first == null || end == null || end.compareTo(first) <= 0 || !decodedStreams.equals(timeBases.keySet())) {
                throw new IllegalArgumentException();
            }
            // 用最早解码起点抵消 Opus 的 codec offset（可为负），保留流内及流间时间空洞。
            double seconds = end.subtract(first).doubleValue();
            if (!Double.isFinite(seconds) || seconds <= 0) throw new IllegalArgumentException();
            return seconds;
        } catch (RuntimeException invalid) {
            throw new ServiceException("无法确认解码媒体完整时长，请重新导出文件后重试");
        }
    }
}
