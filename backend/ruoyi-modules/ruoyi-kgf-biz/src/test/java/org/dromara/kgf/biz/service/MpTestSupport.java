package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;

/** 单元测试里没有 MyBatis 会话工厂；Lambda 查询条件需要先登记实体的表信息。 */
final class MpTestSupport {

    private MpTestSupport() {
    }

    static void initTables(Class<?>... entities) {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        for (Class<?> entity : entities) {
            TableInfoHelper.initTableInfo(assistant, entity);
        }
    }
}
