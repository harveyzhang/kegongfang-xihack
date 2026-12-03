-- 课工坊：后端可见的演示数据改为课工坊品牌，并停用使用公开口令的演示账号（只更新、不删除；重复执行结果相同）
-- 下面是执行前从库里只读 SELECT 出的原值，已转成回滚语句；需要恢复时取消注释后执行：
-- UPDATE sys_user SET nick_name = '疯狂的狮子Li', email = 'crazyLionLi@163.com', phonenumber = '15888888888' WHERE user_id = 1 AND tenant_id = '000000';
-- UPDATE sys_user SET status = '0', nick_name = '本部门及以下 密码666666' WHERE user_id = 3 AND tenant_id = '000000';
-- UPDATE sys_user SET status = '0', nick_name = '仅本人 密码666666' WHERE user_id = 4 AND tenant_id = '000000';
-- UPDATE sys_tenant SET company_name = 'XXX有限公司', intro = '多租户通用后台管理管理系统', contact_phone = '15888888888' WHERE tenant_id = '000000';
-- UPDATE sys_dept SET dept_name = 'XXX科技' WHERE dept_id = 100 AND tenant_id = '000000';
-- UPDATE sys_dept SET dept_name = '深圳总公司' WHERE dept_id = 101 AND tenant_id = '000000';
-- UPDATE sys_dept SET dept_name = '长沙分公司' WHERE dept_id = 102 AND tenant_id = '000000';
-- UPDATE sys_notice SET status = '0' WHERE notice_id = 1 AND tenant_id = '000000';
-- UPDATE sys_notice SET status = '0' WHERE notice_id = 2 AND tenant_id = '000000';
UPDATE sys_user SET nick_name = '课工坊管理员', email = '', phonenumber = '' WHERE user_id = 1 AND tenant_id = '000000';
-- test / test1 使用公开口令 666666：停用，不删除
UPDATE sys_user SET status = '1', nick_name = '演示账号（已停用）' WHERE user_id IN (3, 4) AND tenant_id = '000000';
UPDATE sys_tenant SET company_name = '课工坊平台', intro = '课工坊平台默认租户', contact_phone = NULL WHERE tenant_id = '000000';
UPDATE sys_dept SET dept_name = '课工坊' WHERE dept_id = 100 AND tenant_id = '000000';
UPDATE sys_dept SET dept_name = '平台运营中心' WHERE dept_id = 101 AND tenant_id = '000000';
UPDATE sys_dept SET dept_name = '内容生产中心' WHERE dept_id = 102 AND tenant_id = '000000';
-- 2018 年的上游公告：关闭
UPDATE sys_notice SET status = '1' WHERE notice_id IN (1, 2) AND tenant_id = '000000';
