package org.dromara.kgf.ai.prompt;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.dromara.kgf.ai.domain.KgfPromptTemplate;
import org.dromara.kgf.ai.mapper.KgfPromptTemplateMapper;
import org.springframework.stereotype.Service;

import java.util.Map;

/** 取启用状态下版本号最大的模板并渲染；Run 记录引用返回的版本号。 */
@Service
@RequiredArgsConstructor
public class PromptTemplateService {

    /** active 列取值：1 启用 / 0 停用。 */
    private static final String ACTIVE = "1";

    private final KgfPromptTemplateMapper mapper;

    public RenderedPrompt render(String key, Map<String, String> vars) {
        KgfPromptTemplate tpl = mapper.selectOne(new LambdaQueryWrapper<KgfPromptTemplate>()
            .eq(KgfPromptTemplate::getTplKey, key)
            .eq(KgfPromptTemplate::getActive, ACTIVE)
            .orderByDesc(KgfPromptTemplate::getTplVersion)
            .last("limit 1"));
        if (tpl == null) {
            throw new IllegalStateException("未找到启用的提示词模板: " + key);
        }
        return new RenderedPrompt(key, tpl.getTplVersion(), PromptRenderer.render(tpl.getContent(), vars));
    }
}
