-- Non-sensitive reference dictionary seed data (ZERO user accounts or passwords)

INSERT INTO colleges (code, name, sort_order) VALUES
    ('CS', '计算机与软件学院', 10),
    ('EE', '电子信息工程学院', 20),
    ('ME', '机械与自动化学院', 30),
    ('ECON', '经济管理学院', 40),
    ('FL', '外国语学院', 50);

INSERT INTO categories (code, name, sort_order) VALUES
    ('BOOKS', '教材与考研资料', 10),
    ('DIGITAL', '数码电子', 20),
    ('DORM', '宿舍生活用品', 30),
    ('SPORTS', '运动与骑行', 40),
    ('CLOTHING', '服饰箱包', 50),
    ('OTHER', '其他闲置', 99);

INSERT INTO pickup_points (college_id, name, location_desc, sort_order) VALUES
    (NULL, '图书馆南门广场', '校园中心图书馆正门台阶处', 10),
    (NULL, '第一食堂北门', '一食堂一楼北侧快递柜旁', 20),
    (NULL, '东区宿舍门岗', '东区学生公寓大门保安亭旁', 30),
    (1, '计算机学院一楼大厅', '信息楼一楼大厅休息区', 40);
