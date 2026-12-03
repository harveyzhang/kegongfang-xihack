package org.dromara.kgf.biz.domain.bo;

import lombok.Data;

/** 确认发布：flagged 的课程必须带 confirmFlagged=true，由当前登录人作为确认人。 */
@Data
public class PublishBo {

    private boolean confirmFlagged;
}
