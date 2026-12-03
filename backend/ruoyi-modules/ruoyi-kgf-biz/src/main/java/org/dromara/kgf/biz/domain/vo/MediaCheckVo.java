package org.dromara.kgf.biz.domain.vo;

import org.dromara.kgf.biz.service.KgfAudioService;

/** 一段语音的自检结果（POST /kgf/course/{id}/media/check 的返回行，按语言、课节排序）。 */
public record MediaCheckVo(Long mediaId, Long lessonId, String lang, Integer seq, boolean bytesOk, String bytesBasis,
                           double similarity, boolean passed, String asrText, boolean resynthesized, String error) {

    public static MediaCheckVo from(KgfAudioService.ClipResult r) {
        KgfAudioService.Check c = r.check();
        return new MediaCheckVo(r.media().getId(), r.media().getLessonId(), r.media().getLang(),
            r.lesson() == null ? null : r.lesson().getSeq(), c.bytesOk(), c.bytesBasis(), c.similarity(), c.passed(),
            c.asrText(), r.resynthesized(), c.error());
    }
}
