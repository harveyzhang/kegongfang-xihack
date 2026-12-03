package org.dromara.kgf.ai.minimax;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.dromara.kgf.ai.run.AiCallRunner;
import org.dromara.kgf.ai.run.AiRunRecorder;
import org.dromara.kgf.ai.run.AiTenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

import java.io.IOException;

import static org.mockito.Mockito.mock;

/**
 * 客户端测试公共夹具：本地桩 + 指向桩的配置 + 模拟的 Run 记录器。
 */
abstract class ClientTestSupport {

    protected final ObjectMapper json = new ObjectMapper();
    protected StubServer stub;
    protected MiniMaxProperties props;
    protected AiRunRecorder recorder;
    protected MiniMaxTransport transport;
    protected AiCallRunner runner;

    @BeforeEach
    void startStub() throws IOException {
        stub = StubServer.start();
        props = new MiniMaxProperties();
        props.setBaseUrl(stub.baseUrl());
        props.setApiKey("test-key");
        props.setRetryBackoffMillis(1);
        recorder = mock(AiRunRecorder.class);
        transport = new MiniMaxTransport(props, json);
        runner = new AiCallRunner(recorder, AiTenantContext.fixed("000000"));
    }

    @AfterEach
    void stopStub() {
        stub.close();
    }

    protected JsonNode sentBody(int index) throws IOException {
        return json.readTree(stub.requests().get(index).body());
    }
}
