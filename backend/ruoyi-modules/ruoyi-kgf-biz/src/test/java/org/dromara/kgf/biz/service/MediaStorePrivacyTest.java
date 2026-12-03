package org.dromara.kgf.biz.service;
import org.dromara.common.oss.core.OssClient;
import org.dromara.common.oss.enums.AccessPolicyType;
import org.dromara.common.oss.factory.OssFactory;
import org.dromara.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.mockito.MockMakers;
import java.time.Duration;
import java.io.OutputStream;
import org.springframework.test.util.ReflectionTestUtils;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
@Tag("dev")
class MediaStorePrivacyTest {
    @Test void privateAssetsUseNamedStorageForEveryOperationWithoutChangingCourseStorage() {
        OssClient personal = mock(OssClient.class);
        OssClient courses = mock(OssClient.class);
        try (var factory = mockStatic(OssFactory.class, withSettings().mockMaker(MockMakers.INLINE))) {
            factory.when(OssFactory::instance).thenReturn(courses);
            factory.when(() -> OssFactory.instance("kgf-private-assets")).thenReturn(personal);
            when(personal.getAccessPolicy()).thenReturn(AccessPolicyType.PRIVATE);
            when(personal.createPresignedGetUrl(anyString(), any())).thenReturn("https://storage.example/private");
            var store = new KgfMediaStore();
            ReflectionTestUtils.setField(store, "assetOssConfigKey", "kgf-private-assets");
            String key = "kgf/media-assets/t/u/a.png";
            store.put(key, new byte[]{1}, "image/png");
            store.get(key);
            store.delete(key);
            assertEquals("https://storage.example/private", store.presignGet(key, Duration.ofSeconds(5)));
            verify(personal).upload(any(), eq(key), eq(1L), eq("image/png"));
            verify(personal).download(eq(key), any(OutputStream.class), isNull());
            verify(personal).delete(key);
            verifyNoInteractions(courses);
            store.get("kgf/courses/existing.mp3");
            verify(courses).download(eq("kgf/courses/existing.mp3"), any(OutputStream.class), isNull());
        }
    }

    @Test void namedStorageMustAlsoBePrivateForReadDeleteAndSigning() {
        OssClient personal = mock(OssClient.class);
        try (var factory = mockStatic(OssFactory.class, withSettings().mockMaker(MockMakers.INLINE))) {
            factory.when(() -> OssFactory.instance("kgf-private-assets")).thenReturn(personal);
            when(personal.getAccessPolicy()).thenReturn(AccessPolicyType.PUBLIC);
            var store = new KgfMediaStore();
            ReflectionTestUtils.setField(store, "assetOssConfigKey", "kgf-private-assets");
            String key = "kgf/media-assets/t/u/a.png";
            assertThrows(ServiceException.class, () -> store.get(key));
            assertThrows(ServiceException.class, () -> store.delete(key));
            assertThrows(ServiceException.class, () -> store.presignGet(key, Duration.ofSeconds(5)));
            verify(personal, never()).download(anyString(), any(OutputStream.class), any());
            verify(personal, never()).delete(anyString());
        }
    }
    @Test void publicStorageIsRejectedBeforePrivateUploadOrPreview() {
        OssClient client = mock(OssClient.class);
        try(var factory=mockStatic(OssFactory.class,withSettings().mockMaker(MockMakers.INLINE))) {
            factory.when(OssFactory::instance).thenReturn(client);
            when(client.getAccessPolicy()).thenReturn(AccessPolicyType.PUBLIC);
            var store=new KgfMediaStore();
            assertThrows(ServiceException.class,()->store.put("kgf/media-assets/tenant/user/test.png",new byte[]{1},"image/png"));
            assertThrows(ServiceException.class,()->store.presignGet("kgf/media-assets/tenant/user/test.png",Duration.ofSeconds(120)));
            verify(client,never()).createPresignedGetUrl(anyString(),any());
        }
    }
    @Test void privateConfigurationAllowsShortPreview() {
        OssClient client = mock(OssClient.class);
        try(var factory=mockStatic(OssFactory.class,withSettings().mockMaker(MockMakers.INLINE))) {
            factory.when(OssFactory::instance).thenReturn(client);
            when(client.getAccessPolicy()).thenReturn(AccessPolicyType.PRIVATE);
            when(client.createPresignedGetUrl(anyString(),any())).thenReturn("https://storage.example/signed");
            assertEquals("https://storage.example/signed",new KgfMediaStore().presignGet("kgf/media-assets/t/u/a.png",Duration.ofSeconds(5)));
            verify(client).createPresignedGetUrl("kgf/media-assets/t/u/a.png",Duration.ofSeconds(5));
        }
    }
}
