package org.dromara.kgf.biz.support;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;
import javax.xml.XMLConstants;
import javax.xml.parsers.SAXParserFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.*;
import java.util.zip.ZipInputStream;

/** 有界文本导入；不执行宏、脚本、外部引用或 OCR。 */
public final class DocumentTextExtractor {
    public static final int MAX_BINARY_BYTES = 10 * 1024 * 1024;
    private static final int MAX_TEXT_BYTES = 2 * 1024 * 1024;
    private static final int MAX_XML_BYTES = 8 * 1024 * 1024;
    private static final int MAX_UNZIPPED_BYTES = 32 * 1024 * 1024;
    private static final int MAX_PAGES = 100;
    private static final String WORD_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final ExecutorService READERS = new ThreadPoolExecutor(0,
        Math.max(1, Math.min(2, Integer.getInteger("kgf.document.parallelism", 2))), 30, TimeUnit.SECONDS,
        new SynchronousQueue<>(), task -> { Thread thread = new Thread(task, "kgf-document-reader"); thread.setDaemon(true); return thread; });
    private DocumentTextExtractor() { }

    /** 限制请求等待及解析并发；超时取消是协作式，忙碌线程未退出时拒绝新任务而不无限创建线程。 */
    static String withinBudget(Callable<String> parser, Duration budget) {
        Future<String> task;
        try { task = READERS.submit(parser); }
        catch (RejectedExecutionException e) { throw new IllegalArgumentException("资料解析繁忙，请稍后重试"); }
        try { return task.get(budget.toMillis(), TimeUnit.MILLISECONDS); }
        catch (TimeoutException e) { task.cancel(true); throw new IllegalArgumentException("资料解析超时，请拆分文件后重试"); }
        catch (InterruptedException e) { task.cancel(true); Thread.currentThread().interrupt(); throw new IllegalArgumentException("资料解析已取消"); }
        catch (ExecutionException e) {
            if (e.getCause() instanceof IllegalArgumentException cause) throw cause;
            throw new IllegalArgumentException("文件损坏或格式不受支持，请重新导出文件后上传");
        }
    }

    public static String extract(String fileName, byte[] bytes) {
        String name = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        if (bytes == null || bytes.length == 0) throw new IllegalArgumentException("文件为空");
        if (bytes.length > MAX_BINARY_BYTES) throw new IllegalArgumentException("文件超过 10 MB，请拆分后上传");
        return withinBudget(() -> extractBlocking(name, bytes), Duration.ofSeconds(15));
    }

    private static String extractBlocking(String name, byte[] bytes) {
        try {
            String text;
            if (name.endsWith(".txt") || name.endsWith(".md")) {
                if (bytes.length > MAX_TEXT_BYTES) throw new IllegalArgumentException("文本文件超过 2 MB");
                text = DocParser.decode(bytes);
            } else if (name.endsWith(".docx")) {
                text = docx(bytes);
            } else if (name.endsWith(".pdf")) {
                text = pdf(bytes);
            } else throw new IllegalArgumentException("支持 .md、.txt、.docx 和文字版 .pdf 文件");
            if (text.isBlank()) throw new IllegalArgumentException("未提取到正文，请检查文件或粘贴文本");
            // 与课程生成使用完全相同的归一化和字数上限，预览即生成输入。
            return DocParser.parse(text).fullText();
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("文件损坏或格式不受支持，请重新导出文件后上传");
        }
    }

    private static String docx(byte[] bytes) throws Exception {
        if (bytes.length < 4 || bytes[0] != 'P' || bytes[1] != 'K') throw new IllegalArgumentException("DOCX 文件格式无效");
        byte[] document = null;
        int total = 0;
        int entries = 0;
        // 不解压到文件系统；限制所有条目的实际解压总量，不能信任 ZIP 声明大小。
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (++entries > 1024) throw new IllegalArgumentException("DOCX 内部文件过多");
                int limit = Math.min(MAX_XML_BYTES, MAX_UNZIPPED_BYTES - total);
                byte[] part = zip.readNBytes(limit + 1);
                if (part.length > limit) throw new IllegalArgumentException("DOCX 解压内容过大，请拆分文件");
                total += part.length;
                if ("word/document.xml".equals(entry.getName())) {
                    if (document != null) throw new IllegalArgumentException("DOCX 正文重复");
                    document = part;
                }
            }
        }
        if (document == null) throw new IllegalArgumentException("DOCX 缺少正文");
        var factory = SAXParserFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        var parser = factory.newSAXParser();
        parser.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        parser.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        var output = new BoundedTextWriter();
        parser.parse(new ByteArrayInputStream(document), new DefaultHandler() {
            private boolean text;
            @Override public void startElement(String uri, String local, String q, Attributes attrs) throws SAXException {
                if (!WORD_NS.equals(uri) && !"http://purl.oclc.org/ooxml/wordprocessingml/main".equals(uri)) return;
                if ("t".equals(local)) text = true;
                if ("tab".equals(local)) append(" ");
                if ("br".equals(local)) append("\n");
            }
            @Override public void endElement(String uri, String local, String q) throws SAXException {
                if (!WORD_NS.equals(uri) && !"http://purl.oclc.org/ooxml/wordprocessingml/main".equals(uri)) return;
                if ("t".equals(local)) text = false;
                if ("p".equals(local)) append("\n\n");
            }
            @Override public void characters(char[] chars, int offset, int length) throws SAXException {
                if (text) try { output.write(chars, offset, length); } catch (IOException e) { throw new SAXException(e); }
            }
            private void append(String value) throws SAXException {
                try { output.write(value); } catch (IOException e) { throw new SAXException(e); }
            }
        });
        return output.toString();
    }

    private static String pdf(byte[] bytes) throws IOException {
        Path dir = Files.createTempDirectory("kgf-pdf-");
        Path input = dir.resolve("input.pdf");
        Path output = dir.resolve("output.txt");
        Path error = dir.resolve("error.txt");
        Process process = null;
        try {
            Files.write(input, bytes);
            List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx96m", "-XX:MaxMetaspaceSize=96m", "-Djava.awt.headless=true",
                "-Dloader.main=" + DocumentPdfWorker.class.getName(), "-cp",
                System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"))));
            // Spring Boot fat jar 需要其类加载器；单测/普通 classpath 直接启动 worker。
            boolean boot = false;
            try { Class.forName("org.springframework.boot.loader.launch.PropertiesLauncher"); boot = true; }
            catch (ClassNotFoundException ignored) { }
            command.add(boot ? "org.springframework.boot.loader.launch.PropertiesLauncher" : DocumentPdfWorker.class.getName());
            command.addAll(List.of(input.toString(), output.toString(), error.toString()));
            var builder = new ProcessBuilder(workerCommand(command)).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD);
            builder.environment().clear();
            process = builder.start();
            if (!process.waitFor(15, TimeUnit.SECONDS)) throw new IllegalArgumentException("PDF 解析超时，请拆分后上传");
            if (process.exitValue() != 0) {
                if (process.exitValue() == 75) throw new IllegalArgumentException("文档解析资源繁忙，请稍后重试");
                String code = Files.exists(error) ? Files.readString(error) : "INVALID";
                throw new IllegalArgumentException(switch (code) {
                    case "PASSWORD" -> "PDF 受密码保护，请解密后上传";
                    case "PAGES" -> "PDF 超过 100 页，请拆分后上传";
                    case "NO_TEXT" -> "PDF 没有可提取文字，扫描件请先 OCR 或粘贴识别后的文本";
                    case "TOO_LARGE" -> "PDF 正文过长，请拆分后上传";
                    default -> "PDF 文件无法在资源限制内解析，请重新导出或拆分文件";
                });
            }
            if (!Files.exists(output) || Files.size(output) > (DocParser.MAX_CHARS + 1024L) * 4) {
                throw new IllegalArgumentException("PDF 解析结果无效或过大");
            }
            return Files.readString(output, StandardCharsets.UTF_8);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalArgumentException("PDF 解析已取消或超时");
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
                try { process.waitFor(2, TimeUnit.SECONDS); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
            Files.deleteIfExists(input); Files.deleteIfExists(output); Files.deleteIfExists(error); Files.deleteIfExists(dir);
        }
    }

    /** Linux 启动器与媒体子进程共用资源锁；不经 shell，开发环境默认直接执行 JVM。 */
    static List<String> workerCommand(List<String> command) {
        String launcher = System.getProperty("kgf.document.launcher", "").trim();
        if (launcher.isEmpty()) return command;
        var wrapped = new ArrayList<String>();
        wrapped.add(launcher);
        wrapped.addAll(command);
        return wrapped;
    }

    /** 仅由受限 worker 调用，不能在 Web 请求进程直接运行 PDFBox。 */
    static String pdfInWorker(byte[] bytes) throws IOException {
        if (bytes.length < 5 || !new String(bytes, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-")) {
            throw new IllegalArgumentException("PDF 文件格式无效");
        }
        try (var document = Loader.loadPDF(bytes)) {
            if (document.isEncrypted()) throw new IllegalArgumentException("PASSWORD");
            if (document.getNumberOfPages() > MAX_PAGES) throw new IllegalArgumentException("PAGES");
            var output = new BoundedTextWriter();
            var stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            stripper.setParagraphEnd("\n\n");
            stripper.writeText(document, output);
            String text = output.toString();
            if (text.isBlank()) throw new IllegalArgumentException("NO_TEXT");
            return text;
        } catch (InvalidPasswordException e) {
            throw new IllegalArgumentException("PASSWORD");
        }
    }

    /** 提取时限制输出字符与处理时段，避免无限制积累文本。 */
    private static final class BoundedTextWriter extends Writer {
        private final StringBuilder text = new StringBuilder();
        private final long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        @Override public void write(char[] chars, int offset, int length) throws IOException {
            if (Thread.currentThread().isInterrupted() || System.nanoTime() > deadline) throw new IOException("资料解析超时");
            if (text.length() + length > DocParser.MAX_CHARS + 1024) throw new IOException("资料正文过长");
            text.append(chars, offset, length);
        }
        @Override public void flush() { }
        @Override public void close() { }
        @Override public String toString() { return text.toString(); }
    }
}
