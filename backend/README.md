# 课工坊后端

Java 21 / Spring Boot。工程入口、开发步骤与能力边界见[项目README](../README.md)，部署见[Linux部署说明](../deploy/prod/README.md)。

构建与测试需要 Java 21、Maven，以及 PATH 中的 FFmpeg / ffprobe。媒体用例会解码合成测试音视频；缺少工具会失败，不应跳过这些测试。Linux后端镜像已包含媒体工具，GitHub CI会在运行测试前安装。

构建与测试（从本目录执行）：

```bash
mvn -pl ruoyi-admin -am package -Pdev -DskipTests=false
```

业务模块为ruoyi-kgf-ai和ruoyi-kgf-biz，system/common保留实际认证、权限和租户依赖。数据库只支持本产品已维护的MySQL迁移；不包含上游工作流、调度和代码生成器。

运行秘密通过环境注入，不将真实配置写回资源文件。上游来源见[UPSTREAM](../docs/UPSTREAM.md)，[MIT许可证](LICENSE)保留。

本次课工坊软件及原创文档按 [AGPL-3.0-only](../LICENSE) 发行；上面的 MIT 文件保留底座授权，范围见 [许可说明](../docs/LICENSE-SCOPE.md)。
