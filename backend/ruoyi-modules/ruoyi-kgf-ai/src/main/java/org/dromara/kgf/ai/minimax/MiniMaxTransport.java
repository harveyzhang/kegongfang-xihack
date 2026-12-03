package org.dromara.kgf.ai.minimax;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * MiniMax 供应方的传输层（kgf.ai.minimax.* 配置）。
 */
@Component
public class MiniMaxTransport extends AiHttpTransport {

    /**
     * Spring 使用此构造器。应用共享的 ObjectMapper 把 BigDecimal 序列化成字符串（ruoyi-common-json 的 JacksonConfig），
     * 会破坏请求体里的数字，所以这里自带一个普通 mapper，不注入共享的。
     */
    @Autowired
    public MiniMaxTransport(MiniMaxProperties props) {
        this(props, new ObjectMapper());
    }

    /**
     * 指定 mapper 的构造器，供测试使用。
     */
    public MiniMaxTransport(MiniMaxProperties props, ObjectMapper mapper) {
        super(props, mapper);
    }
}
