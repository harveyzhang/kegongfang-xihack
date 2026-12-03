package org.dromara.kgf.biz.service;

import java.time.Duration;

/**
 * 真人资产对象存储边界。实现可以使用本地 MinIO/S3，测试使用 FakeObjectStore；业务层不接触供应商 SDK。
 */
public interface KgfMediaObjectStore {

    void put(String objectKey, byte[] data, String contentType);

    byte[] get(String objectKey);

    /** 显式清理必须把失败返回给调用方，不能伪报成功。 */
    void delete(String objectKey);

    String presignGet(String objectKey, Duration ttl);

    void deleteQuietly(String objectKey);
}
