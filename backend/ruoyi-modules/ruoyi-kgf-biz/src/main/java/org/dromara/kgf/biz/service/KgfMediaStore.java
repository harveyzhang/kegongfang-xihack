package org.dromara.kgf.biz.service;

import lombok.extern.slf4j.Slf4j;
import org.dromara.common.oss.factory.OssFactory;
import org.dromara.common.oss.core.OssClient;
import org.dromara.common.oss.enums.AccessPolicyType;
import org.dromara.common.core.exception.ServiceException;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Duration;

/**
 * 课程媒体使用平台默认存储；个人原始素材可指定独立私有存储，所有操作按相同规则路由。
 * 数据库只存对象键；课程媒体经公开接口门禁读取，私人素材仅提供短时授权预览。
 */
@Slf4j
@Component
public class KgfMediaStore implements KgfMediaObjectStore {
    @Value("${kgf.media-assets.oss-config-key:}")
    private String assetOssConfigKey = "";

    @Override
    public void put(String key, byte[] data, String contentType) {
        clientFor(key).upload(new ByteArrayInputStream(data), key, (long) data.length, contentType);
    }

    @Override
    public byte[] get(String key) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        clientFor(key).download(key, out, null);
        return out.toByteArray();
    }

    @Override
    public void delete(String key) {
        clientFor(key).delete(key);
    }

    /** 删除对象；失败只告警（孤儿对象不影响业务）。 */
    @Override
    public void deleteQuietly(String key) {
        try {
            delete(key);
        } catch (RuntimeException e) {
            log.warn("对象清理失败，需管理员核对；未记录存储地址或原始异常");
        }
    }

    @Override
    public String presignGet(String key, Duration ttl) {
        return clientFor(key).createPresignedGetUrl(key, ttl);
    }
    /** 私人原始素材禁止写入声明为公开的存储配置；桶的实际匿名访问仍需部署时独立验证。 */
    private OssClient clientFor(String key) {
        boolean personal = key != null && key.startsWith("kgf/media-assets/");
        String configKey = assetOssConfigKey == null ? "" : assetOssConfigKey.trim();
        OssClient client = personal && !configKey.isEmpty() ? OssFactory.instance(configKey) : OssFactory.instance();
        if (personal && client.getAccessPolicy() != AccessPolicyType.PRIVATE) {
            throw new ServiceException("真人素材要求私有存储配置，请管理员核对桶权限后重试");
        }
        return client;
    }

}
