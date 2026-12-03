package org.dromara.kgf.biz.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.tenant.core.TenantEntity;

import java.util.Date;

/** 课程与真人资产版本的绑定；撤回/删除资产会把绑定传播为 invalidated。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_course_asset_ref")
public class KgfCourseAssetRef extends TenantEntity {

    public static final String ACTIVE = "active";
    public static final String INVALIDATED = "invalidated";
    public static final String AVATAR = "avatar";
    public static final String VOICE = "voice";

    @TableId(value = "id")
    private Long id;
    private Long courseId;
    private Long assetId;
    private Integer assetVersion;
    private String role;
    private String status;
    private Date invalidatedAt;
}
