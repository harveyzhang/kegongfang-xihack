package org.dromara.kgf.biz.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;
import org.dromara.kgf.biz.domain.KgfVoiceProfile;

import java.util.Date;
import java.util.List;

public interface KgfVoiceProfileMapper extends BaseMapperPlus<KgfVoiceProfile, KgfVoiceProfile> {
    @Select("SELECT user_id FROM sys_user WHERE tenant_id=#{tenant} AND user_id=#{owner} FOR UPDATE")
    Long lockOwner(@Param("tenant") String tenant, @Param("owner") Long owner);

    @Select("SELECT * FROM kgf_voice_profile WHERE tenant_id=#{tenant} AND owner_id=#{owner} AND request_id=#{requestId}")
    KgfVoiceProfile findRequest(@Param("tenant") String tenant, @Param("owner") Long owner, @Param("requestId") String requestId);

    @Select("SELECT * FROM kgf_voice_profile WHERE tenant_id=#{tenant} AND owner_id=#{owner} AND asset_id=#{asset} AND asset_version=#{version} AND provider='minimax'")
    KgfVoiceProfile findSource(@Param("tenant") String tenant, @Param("owner") Long owner, @Param("asset") Long asset, @Param("version") Integer version);

    @Select("SELECT * FROM kgf_voice_profile WHERE tenant_id=#{tenant} AND owner_id=#{owner} AND id=#{id} FOR UPDATE")
    KgfVoiceProfile lockProfile(@Param("tenant") String tenant, @Param("owner") Long owner, @Param("id") Long id);

    @Select("SELECT COUNT(*) FROM kgf_voice_profile WHERE tenant_id=#{tenant} AND owner_id=#{owner} AND create_time >= #{since}")
    long countToday(@Param("tenant") String tenant, @Param("owner") Long owner, @Param("since") Date since);

    @Select("SELECT COUNT(*) FROM kgf_voice_profile WHERE tenant_id=#{tenant} AND owner_id=#{owner} AND status IN ('queued','uploading','cloning') AND lease_expires_at > #{now}")
    long countActive(@Param("tenant") String tenant, @Param("owner") Long owner, @Param("now") Date now);

    @Select("SELECT * FROM kgf_voice_profile WHERE tenant_id=#{tenant} AND owner_id=#{owner} ORDER BY create_time DESC LIMIT 200")
    List<KgfVoiceProfile> listOwned(@Param("tenant") String tenant, @Param("owner") Long owner);

    @Select("SELECT * FROM kgf_voice_profile WHERE tenant_id=#{tenant} AND owner_id=#{owner} AND asset_id=#{asset}")
    List<KgfVoiceProfile> listSource(@Param("tenant") String tenant, @Param("owner") Long owner, @Param("asset") Long asset);
}
