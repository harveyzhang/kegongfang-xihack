# 资料文件导入

创建课程支持 MD/TXT（≤2MiB）、DOCX/文字PDF（≤10MiB），正文最多30000字符。新增 `POST /kgf/course/source-preview` 只提取文本，不创建课程或调用模型；页面先展示解析正文，错误时阻止生成。`POST /generate` 再次独立解析校验，不能绕过预览限制。

DOCX 使用JDK ZIP/SAX，支持Transitional和Strict OOXML，保留段落/表格中的正文顺序；禁用DTD、外部实体和外部schema，最多1024条目、单条8MiB、总解压32MiB。

PDF 使用 Apache PDFBox 3.0.8，运行在独立 JVM（heap96MiB、metaspace96MiB），父进程最多等待15秒，超时终止worker，最多100页。不能解析扫描图像或加密PDF时明确提示OCR/解密，不把空白或乱码作为正文。源码和打包后的Spring Boot fat JAR两条worker路径均已用合成PDF验证。

解析最多两个并发；DOCX取消采用协作中断，解析未退出时不会无限创建线程。界面保存的是解析文本，原始文档不自动发送给额外外部服务。PDFBox按[官方3.x Loader说明](https://pdfbox.apache.org/3.0/migration.html)接入。
