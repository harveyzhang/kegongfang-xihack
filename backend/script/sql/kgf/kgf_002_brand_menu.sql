-- 课工坊：隐藏若依自带、课工坊用不到的菜单（不删除，可随时恢复为 visible='0'）
-- 执行前 visible='0'、执行后变为 '1' 的行：2, 3, 4, 5, 11616, 11618, 102, 103, 104, 105, 106, 107, 108, 118, 123
-- 回滚：UPDATE sys_menu SET visible = '0' WHERE menu_id IN (2, 3, 4, 5, 11616, 11618, 102, 103, 104, 105, 106, 107, 108, 118, 123);
UPDATE sys_menu SET visible = '1' WHERE menu_id IN (2, 3, 4, 5, 11616, 11618);
UPDATE sys_menu SET visible = '1' WHERE parent_id = 1 AND path NOT IN ('user', 'role');
