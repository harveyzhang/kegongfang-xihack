package org.dromara.kgf.biz.service;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.biz.config.KgfLedgerProperties;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfLedgerEntry;
import org.dromara.kgf.biz.domain.KgfLesson;
import org.dromara.kgf.biz.domain.KgfOrder;
import org.dromara.kgf.biz.support.LicenseContent;
import org.dromara.kgf.biz.domain.vo.VerifyVo;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfLedgerEntryMapper;
import org.dromara.kgf.biz.mapper.KgfLessonMapper;
import org.dromara.kgf.biz.mapper.KgfMediaMapper;
import org.dromara.kgf.biz.mapper.KgfOrderMapper;
import org.dromara.kgf.biz.support.CanonicalJson;
import org.dromara.kgf.biz.support.LedgerCrypto;
import org.dromara.kgf.biz.support.TamperDemo;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import java.io.Serializable;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 公开核验：发布后通过；篡改一字后内容哈希失败；恢复后再次通过；链被改动也失败。 */
@Tag("dev")
class PublicVerifyTest {

    private final KgfCourseMapper courseMapper = mock(KgfCourseMapper.class);
    private final KgfLessonMapper lessonMapper = mock(KgfLessonMapper.class);
    private final KgfLedgerEntryMapper entryMapper = mock(KgfLedgerEntryMapper.class);
    private final KgfOrderMapper orderMapper = mock(KgfOrderMapper.class);

    private final List<KgfLedgerEntry> stored = new ArrayList<>();
    private KgfCourse course;
    private KgfLesson firstLesson;
    private KgfLedgerService ledger;
    private KgfPublicService service;

    @BeforeAll
    static void registerTables() {
        MpTestSupport.initTables(KgfCourse.class, KgfLesson.class, KgfLedgerEntry.class);
    }

    @BeforeEach
    void setUp() throws Exception {
        KeyPair keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        KgfLedgerProperties properties = new KgfLedgerProperties();
        properties.setPrivateKey(Base64.getEncoder().encodeToString(keys.getPrivate().getEncoded()));
        properties.setPublicKey(Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()));
        ledger = new KgfLedgerService(entryMapper, properties);

        when(entryMapper.selectOne(any())).thenAnswer(inv -> stored.isEmpty() ? null : stored.get(stored.size() - 1));
        when(entryMapper.insert(any(KgfLedgerEntry.class))).thenAnswer(inv -> {
            KgfLedgerEntry entry = inv.getArgument(0);
            entry.setId(7000L + entry.getSeq());
            stored.add(entry);
            return 1;
        });
        when(entryMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(stored));
        when(entryMapper.selectById(any(Serializable.class))).thenAnswer(inv -> stored.stream()
            .filter(e -> e.getId().equals(inv.getArgument(0))).findFirst().orElse(null));

        course = new KgfCourse();
        course.setId(555L);
        course.setTitle("门店新员工上岗微课");
        course.setSummary("从开店准备到收银对账。");
        course.setVersion(1);
        course.setStatus(KgfCourse.PUBLISHED);
        List<KgfLesson> lessons = new ArrayList<>();
        for (int seq = 1; seq <= 3; seq++) {
            KgfLesson lesson = new KgfLesson();
            lesson.setId(600L + seq);
            lesson.setCourseId(555L);
            lesson.setLang("zh");
            lesson.setSeq(seq);
            lesson.setTitle("第" + seq + "课");
            lesson.setScript("开店前三十分钟，店员到岗打卡并换好工服。第" + seq + "课。");
            lesson.setKeyPointsJson("[{\"text\":\"点\",\"anchors\":[\"P1\"]}]");
            lesson.setQuizJson("[]");
            lessons.add(lesson);
        }
        firstLesson = lessons.get(0);
        when(courseMapper.selectOne(any())).thenAnswer(inv -> course);
        when(lessonMapper.selectList(any())).thenAnswer(inv -> lessons);

        service = new KgfPublicService(courseMapper, lessonMapper, mock(KgfMediaMapper.class), ledger,
            mock(KgfMediaStore.class), orderMapper, mock(KgfMediaAssetService.class), mock(KgfVoiceResolver.class));
    }

    private KgfLedgerEntry publish() {
        return ledger.append("course", course.getId(), CanonicalJson.contentHash(course, List.of(
            firstLesson, lesson(1), lesson(2))));
    }

    private KgfLesson lesson(int index) {
        return lessonMapper.selectList(null).get(index);
    }

    @Test
    void publishedCoursePassesAllThreeChecks() {
        KgfLedgerEntry entry = publish();

        VerifyVo result = service.verify(entry.getId());

        assertTrue(result.passed());
        assertTrue(result.checks().contentHash());
        assertTrue(result.checks().chain());
        assertTrue(result.checks().signature());
        assertEquals("门店新员工上岗微课", result.courseTitle());
        assertEquals(1L, result.entry().seq());
        assertEquals(LedgerCrypto.ZERO_HASH, result.entry().prevHash());
        assertEquals(entry.getCreatedAt().getTime(), result.entry().createdAtMillis());
        assertEquals(ledger.publicKeyBase64(), result.publicKey());
        assertFalse(result.publicKey().isBlank());
    }

    @Test
    void tamperingOneCharacterFailsTheContentCheckAndRestoringPassesAgain() {
        KgfLedgerEntry entry = publish();
        String original = firstLesson.getScript();

        TamperDemo.Result tampered = TamperDemo.tamper(original);
        firstLesson.setScript(tampered.tampered());
        VerifyVo failed = service.verify(entry.getId());
        assertFalse(failed.passed());
        assertFalse(failed.checks().contentHash());
        assertTrue(failed.checks().chain(), "链本身没动过");
        assertTrue(failed.checks().signature(), "签名本身没动过");

        firstLesson.setScript(TamperDemo.restore(firstLesson.getScript(), tampered.original()));
        assertEquals(original, firstLesson.getScript());
        assertTrue(service.verify(entry.getId()).passed());
    }

    @Test
    void laterEntriesDoNotDisturbEarlierOnesButAForgedEntryBreaksTheChain() {
        KgfLedgerEntry first = publish();
        ledger.append("course", 556L, LedgerCrypto.sha256Hex("另一门课"));
        ledger.append("course", 557L, LedgerCrypto.sha256Hex("又一门课"));
        assertEquals(List.of(1L, 2L, 3L), stored.stream().map(KgfLedgerEntry::getSeq).toList());
        assertEquals(stored.get(0).getEntryHash(), stored.get(1).getPrevHash());
        assertTrue(service.verify(first.getId()).passed());

        // 有人改了第 2 条的内容哈希：整链不再成立，核验第 1 条也不应通过
        stored.get(1).setContentHash(LedgerCrypto.sha256Hex("改过"));
        VerifyVo result = service.verify(first.getId());
        assertFalse(result.checks().chain());
        assertFalse(result.passed());
    }

    @Test
    void unpublishedCourseOrMissingEntryCannotPass() {
        KgfLedgerEntry entry = publish();
        course = null;
        VerifyVo result = service.verify(entry.getId());
        assertFalse(result.checks().contentHash());
        assertFalse(result.passed());
        assertEquals("", result.courseTitle());

        assertThrows(ServiceException.class, () -> service.verify(123456L));
    }

    @Test
    void offlineCourseStillVerifiesAndTheResultSaysItIsOffline() {
        KgfLedgerEntry entry = publish();
        course.setStatus(KgfCourse.OFFLINE);

        VerifyVo result = service.verify(entry.getId());

        assertTrue(result.passed(), "下架后存证与内容都还在，仍可核验");
        assertEquals("offline", result.courseStatus());
        assertEquals("课程已下架", result.note());
        assertEquals("门店新员工上岗微课", result.courseTitle());
    }

    @Test
    void publishedCourseHasNoNote() {
        VerifyVo result = service.verify(publish().getId());
        assertEquals("published", result.courseStatus());
        assertEquals("", result.note());
    }

    @Test
    void deletedCourseKeepsTheChainVerifiableAndShowsThePermanentRecordNote() {
        KgfLedgerEntry entry = publish();
        course = null;

        VerifyVo result = service.verify(entry.getId());

        assertEquals("deleted", result.courseStatus());
        assertEquals("课程已删除，存证记录永久保留", result.note());
        assertFalse(result.checks().contentHash(), "内容已无从复算");
        assertTrue(result.checks().chain(), "链条目仍在");
        assertTrue(result.checks().signature(), "签名仍可验证");
        assertFalse(result.passed());
        assertEquals("", result.courseTitle());
        assertEquals(entry.getContentHash(), result.entry().contentHash());
    }

    @Test
    void publicCoursePageSaysOfflineForAnOfflineCourseAndNotPublishedForOthers() {
        when(courseMapper.selectOne(any())).thenReturn(null);
        when(courseMapper.selectCount(any())).thenReturn(1L);
        ServiceException offline = assertThrows(ServiceException.class, () -> service.course(555L, "zh"));
        assertEquals("课程已下架", offline.getMessage());

        when(courseMapper.selectCount(any())).thenReturn(0L);
        ServiceException missing = assertThrows(ServiceException.class, () -> service.course(555L, "zh"));
        assertEquals("课程不存在或尚未发布", missing.getMessage());
    }

    @Test
    void featuredOnlyLooksAtPublishedCourses() {
        when(courseMapper.selectOne(any())).thenReturn(null);
        assertEquals(null, service.featured());

        ArgumentCaptor<LambdaQueryWrapper<KgfCourse>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(courseMapper).selectOne(captor.capture());
        LambdaQueryWrapper<KgfCourse> wrapper = captor.getValue();
        assertTrue(wrapper.getSqlSegment().contains("status"));
        assertTrue(wrapper.getParamNameValuePairs().containsValue("published"));
        assertFalse(wrapper.getParamNameValuePairs().containsValue("offline"));
    }

    private KgfOrder licenseOrder() {
        String json = LicenseContent.json("KGF20261003AAAA", "org_license", 555L, "门店新员工上岗微课", 1, "示例培训机构",
            LicenseContent.ORG_SCOPE, 99_000, 1_759_478_400_123L);
        KgfOrder order = new KgfOrder();
        order.setId(88L);
        order.setOrderNo("KGF20261003AAAA");
        order.setOrderType("org_license");
        order.setCourseId(555L);
        order.setCourseTitle("门店新员工上岗微课");
        order.setBuyerName("示例培训机构");
        order.setAmountFen(99_000);
        order.setLicenseJson(json);
        when(orderMapper.selectById(any(Serializable.class))).thenAnswer(inv -> order);
        return order;
    }

    @Test
    void aLicenseEntryVerifiesAgainstTheOrderSnapshot() {
        KgfOrder order = licenseOrder();
        KgfLedgerEntry entry = ledger.append("license", order.getId(), LedgerCrypto.sha256Hex(order.getLicenseJson()));

        VerifyVo result = service.verify(entry.getId());

        assertTrue(result.passed());
        assertEquals("license", result.courseStatus());
        assertEquals("KGF20261003AAAA", result.licenseOrderNo());
        assertEquals("门店新员工上岗微课", result.courseTitle());
        assertEquals("授权证书：订单 KGF20261003AAAA，被授权方 示例培训机构", result.note());
        assertEquals("license", result.entry().objectType());
    }

    @Test
    void aTamperedLicenseSnapshotOrOrderRowFailsTheContentCheckButNotTheChain() {
        KgfOrder order = licenseOrder();
        KgfLedgerEntry entry = ledger.append("license", order.getId(), LedgerCrypto.sha256Hex(order.getLicenseJson()));

        order.setAmountFen(1);
        VerifyVo amountChanged = service.verify(entry.getId());
        assertFalse(amountChanged.passed(), "订单金额与授权原文不一致");
        assertFalse(amountChanged.checks().contentHash());
        assertTrue(amountChanged.checks().chain());
        assertTrue(amountChanged.checks().signature());

        order.setAmountFen(99_000);
        order.setLicenseJson(order.getLicenseJson().replace("示例培训机构", "冒名机构"));
        assertFalse(service.verify(entry.getId()).passed(), "授权原文被改，哈希对不上");

        order.setLicenseJson(null);
        assertFalse(service.verify(entry.getId()).checks().contentHash());
    }

    @Test
    void aLicenseEntryWhoseOrderIsGoneCannotPass() {
        KgfOrder order = licenseOrder();
        KgfLedgerEntry entry = ledger.append("license", order.getId(), LedgerCrypto.sha256Hex(order.getLicenseJson()));
        when(orderMapper.selectById(any(Serializable.class))).thenReturn(null);

        VerifyVo result = service.verify(entry.getId());

        assertFalse(result.passed());
        assertEquals("", result.licenseOrderNo());
        assertTrue(result.checks().chain());
    }
}
