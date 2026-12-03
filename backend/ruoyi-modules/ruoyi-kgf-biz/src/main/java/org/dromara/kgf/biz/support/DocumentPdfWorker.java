package org.dromara.kgf.biz.support;

import java.nio.file.Files;
import java.nio.file.Path;

/** 专用受限 JVM 入口，无网络或供应商调用，出错只返回固定错误码。 */
public final class DocumentPdfWorker {
    private DocumentPdfWorker() { }
    public static void main(String[] args) throws Exception {
        if (args.length != 3) System.exit(2);
        Path input = Path.of(args[0]);
        Path output = Path.of(args[1]);
        Path error = Path.of(args[2]);
        try {
            if (Files.size(input) > DocumentTextExtractor.MAX_BINARY_BYTES) throw new IllegalArgumentException("TOO_LARGE");
            String result = DocumentTextExtractor.pdfInWorker(Files.readAllBytes(input));
            if (result.length() > DocParser.MAX_CHARS) throw new IllegalArgumentException("TOO_LARGE");
            Files.writeString(output, result);
        } catch (Exception failure) {
            String code = failure.getMessage();
            Files.writeString(error, java.util.Set.of("PASSWORD", "PAGES", "NO_TEXT", "TOO_LARGE").contains(code == null ? "" : code) ? code : "INVALID");
            System.exit(1);
        }
    }
}
