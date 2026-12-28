-- 系统用户表
CREATE TABLE IF NOT EXISTS sys_user (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    username VARCHAR(50) NOT NULL UNIQUE,              -- 用户名
    password VARCHAR(200) NOT NULL,                    -- 密码（BCrypt加密）
    status TINYINT DEFAULT 1,                          -- 状态 1:正常 0:禁用
    last_login_time DATETIME,                          -- 最后登录时间
    last_login_ip VARCHAR(50),                         -- 最后登录IP
    created_time DATETIME DEFAULT (datetime('now', 'localtime')),  -- 创建时间
    updated_time DATETIME DEFAULT (datetime('now', 'localtime'))   -- 更新时间
);

-- 登录Token表
CREATE TABLE IF NOT EXISTS sys_login_token (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id BIGINT NOT NULL,                           -- 关联用户ID
    token VARCHAR(500) NOT NULL,                       -- JWT Token
    device_id VARCHAR(100),                            -- 设备标识（User-Agent哈希）
    login_ip VARCHAR(50),                              -- 登录IP
    expire_time DATETIME NOT NULL,                     -- 过期时间
    created_time DATETIME DEFAULT (datetime('now', 'localtime')),  -- 创建时间
    updated_time DATETIME DEFAULT (datetime('now', 'localtime')),  -- 更新时间
    FOREIGN KEY (user_id) REFERENCES sys_user(id)
);

-- 索引
CREATE INDEX IF NOT EXISTS idx_sys_user_username ON sys_user(username);
CREATE INDEX IF NOT EXISTS idx_sys_login_token_user_id ON sys_login_token(user_id);
CREATE INDEX IF NOT EXISTS idx_sys_login_token_token ON sys_login_token(token);
CREATE INDEX IF NOT EXISTS idx_sys_login_token_expire_time ON sys_login_token(expire_time);

-- 触发器
CREATE TRIGGER IF NOT EXISTS update_sys_user_time
AFTER UPDATE ON sys_user
BEGIN
    UPDATE sys_user SET updated_time = CURRENT_TIMESTAMP WHERE id = NEW.id;
END;
CREATE TRIGGER IF NOT EXISTS update_sys_login_token_time
AFTER UPDATE ON sys_login_token
BEGIN
    UPDATE sys_login_token SET updated_time = CURRENT_TIMESTAMP WHERE id = NEW.id;
END;
-- 闲鱼账号表
CREATE TABLE IF NOT EXISTS xianyu_account (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    account_note VARCHAR(100),                    -- 闲鱼账号备注
    unb VARCHAR(100),                             -- UNB标识
    device_id VARCHAR(100),                       -- 设备ID（UUID格式-用户ID，用于WebSocket连接）
    status TINYINT DEFAULT 1,                     -- 账号状态 1:正常 -1:需要手机号验证
    created_time DATETIME DEFAULT (datetime('now', 'localtime')),  -- 创建时间
    updated_time DATETIME DEFAULT (datetime('now', 'localtime'))   -- 更新时间
);

-- 闲鱼Cookie表
CREATE TABLE IF NOT EXISTS xianyu_cookie (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    xianyu_account_id BIGINT NOT NULL,            -- 关联的闲鱼账号ID
    cookie_text TEXT,                             -- 完整的Cookie字符串
    m_h5_tk VARCHAR(500),                         -- _m_h5_tk token（用于API签名）
    cookie_status TINYINT DEFAULT 1,              -- Cookie状态 1:有效 2:过期 3:失效
    expire_time DATETIME,                         -- 过期时间
    websocket_token TEXT,                         -- WebSocket accessToken
    token_expire_time INTEGER,                    -- Token过期时间戳（毫秒）
    created_time DATETIME DEFAULT (datetime('now', 'localtime')),  -- 创建时间
    updated_time DATETIME DEFAULT (datetime('now', 'localtime')),  -- 更新时间
    FOREIGN KEY (xianyu_account_id) REFERENCES xianyu_account(id)
);

-- 创建索引
CREATE INDEX IF NOT EXISTS idx_account_unb ON xianyu_account(unb);
CREATE INDEX IF NOT EXISTS idx_cookie_account_id ON xianyu_cookie(xianyu_account_id);
CREATE INDEX IF NOT EXISTS idx_cookie_status ON xianyu_cookie(cookie_status);
CREATE INDEX IF NOT EXISTS idx_token_expire_time ON xianyu_cookie(token_expire_time);

-- 创建更新时间触发器（SQLite不支持ON UPDATE CURRENT_TIMESTAMP，需要用触发器）
-- 注意：触发器使用特殊分隔符 $$
CREATE TRIGGER IF NOT EXISTS update_xianyu_account_time 
AFTER UPDATE ON xianyu_account
BEGIN
    UPDATE xianyu_account SET updated_time = CURRENT_TIMESTAMP WHERE id = NEW.id;
END;
CREATE TRIGGER IF NOT EXISTS update_xianyu_cookie_time 
AFTER UPDATE ON xianyu_cookie
BEGIN
    UPDATE xianyu_cookie SET updated_time = CURRENT_TIMESTAMP WHERE id = NEW.id;
END;
-- 闲鱼商品信息表
CREATE TABLE IF NOT EXISTS xianyu_goods (
    id BIGINT PRIMARY KEY,                        -- 表ID（使用雪花ID）
    xy_good_id VARCHAR(100) NOT NULL,             -- 闲鱼商品ID
    xianyu_account_id BIGINT,                     -- 关联的闲鱼账号ID
    title VARCHAR(500),                           -- 商品标题
    cover_pic TEXT,                               -- 封面图片URL
    info_pic TEXT,                                -- 商品详情图片（JSON数组）
    detail_info TEXT,                             -- 商品详情信息（预留字段）
    detail_url TEXT,                              -- 商品详情页URL
    sold_price VARCHAR(50),                           -- 商品价格
    sku_count INTEGER DEFAULT 0,                     -- SKU数量
    status TINYINT DEFAULT 0,                         -- 商品状态 0:在售 1:已下架 2:已售出
    created_time DATETIME DEFAULT (datetime('now', 'localtime')),  -- 创建时间
    updated_time DATETIME DEFAULT (datetime('now', 'localtime')),  -- 更新时间
    FOREIGN KEY (xianyu_account_id) REFERENCES xianyu_account(id)
);

-- 创建商品表索引
CREATE UNIQUE INDEX IF NOT EXISTS idx_goods_xy_good_id ON xianyu_goods(xy_good_id);
CREATE INDEX IF NOT EXISTS idx_goods_status ON xianyu_goods(status);
CREATE INDEX IF NOT EXISTS idx_goods_account_id ON xianyu_goods(xianyu_account_id);

-- 创建商品表更新时间触发器
CREATE TRIGGER IF NOT EXISTS update_xianyu_goods_time
AFTER UPDATE ON xianyu_goods
BEGIN
    UPDATE xianyu_goods SET updated_time = CURRENT_TIMESTAMP WHERE id = NEW.id;
END;
-- 闲鱼聊天消息表
CREATE TABLE IF NOT EXISTS xianyu_chat_message (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    
    -- 关联信息
    xianyu_account_id BIGINT NOT NULL,            -- 关联的闲鱼账号ID
    
    -- WebSocket消息字段
    lwp VARCHAR(50),                              -- websocket消息类型，比如："/s/para"
    pnm_id VARCHAR(100) NOT NULL,                 -- 对应的消息pnmid，比如："3813496236127.PNM"（字段1.3）
    s_id VARCHAR(100),                            -- 消息聊天框id，比如："55435931514@goofish"（字段1.2）
    
    -- 消息内容
    content_type INTEGER,                         -- 消息类别，contentType=1用户消息，32系统消息（字段1.6.3.5中的contentType）
    msg_content TEXT,                             -- 消息内容，对应1.10.reminderContent
    
    -- 发送者信息
    sender_user_name VARCHAR(200),                -- 发送者用户名称，对应1.10.reminderTitle
    sender_user_id VARCHAR(100),                  -- 发送者用户id，对应1.10.senderUserId
    sender_app_v VARCHAR(50),                     -- 发送者app版本，对应1.10._appVersion
    sender_os_type VARCHAR(20),                   -- 发送者系统版本，对应1.10._platform
    
    -- 消息链接
    reminder_url TEXT,                            -- 消息链接，对应1.10.reminderUrl
    xy_goods_id VARCHAR(100),                     -- 闲鱼商品ID，从reminder_url中的itemId参数解析
    
    -- 完整消息体
    complete_msg TEXT NOT NULL,                   -- 完整的消息体JSON
    
    -- 时间信息
    message_time BIGINT,                          -- 消息时间戳（毫秒，字段1.5）
    create_time DATETIME DEFAULT (datetime('now', 'localtime')),  -- 创建时间
    
    -- 外键约束
    FOREIGN KEY (xianyu_account_id) REFERENCES xianyu_account(id)
);

-- 创建聊天消息表索引
CREATE INDEX IF NOT EXISTS idx_chat_message_account_id ON xianyu_chat_message(xianyu_account_id);
CREATE INDEX IF NOT EXISTS idx_chat_message_pnm_id ON xianyu_chat_message(pnm_id);
CREATE INDEX IF NOT EXISTS idx_chat_message_s_id ON xianyu_chat_message(s_id);
CREATE INDEX IF NOT EXISTS idx_chat_message_sender_user_id ON xianyu_chat_message(sender_user_id);
CREATE INDEX IF NOT EXISTS idx_chat_message_content_type ON xianyu_chat_message(content_type);
CREATE INDEX IF NOT EXISTS idx_chat_message_time ON xianyu_chat_message(message_time);
CREATE INDEX IF NOT EXISTS idx_chat_message_goods_id ON xianyu_chat_message(xy_goods_id);

-- 创建唯一索引，防止重复消息
CREATE UNIQUE INDEX IF NOT EXISTS idx_chat_message_unique 
ON xianyu_chat_message(xianyu_account_id, pnm_id);

-- 商品配置表
CREATE TABLE IF NOT EXISTS xianyu_goods_config (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    xianyu_account_id BIGINT NOT NULL,                -- 闲鱼账号ID
    xianyu_goods_id BIGINT,                           -- 本地闲鱼商品ID
    xy_goods_id VARCHAR(100) NOT NULL,                -- 闲鱼的商品ID
    xianyu_auto_delivery_on TINYINT DEFAULT 0,        -- 自动发货开关：1-开启，0-关闭，默认关闭
    xianyu_auto_reply_on TINYINT DEFAULT 0,           -- AI回复开关：1-开启，0-关闭，默认关闭
    xianyu_auto_reply_context_on TINYINT DEFAULT 1,   -- 携带上下文开关：1-开启，0-关闭，默认开启，跟随AI回复开关
    xianyu_keyword_reply_on TINYINT DEFAULT 0,        -- 关键词回复开关：1-开启，0-关闭，默认关闭
    human_intervention_on TINYINT DEFAULT 0,          -- 人工干预开关：1-开启，0-关闭，默认关闭。开启后延时任务到期时若卖家已人工回复则取消自动回复
    human_intervention_minutes INTEGER DEFAULT 10,    -- 人工干预不回复持续时间（分钟），默认10
    fixed_material TEXT,                              -- 固定资料（用于AI自动回复）
    create_time DATETIME DEFAULT (datetime('now', 'localtime')),   -- 创建时间
    update_time DATETIME DEFAULT (datetime('now', 'localtime')),   -- 更新时间
    FOREIGN KEY (xianyu_account_id) REFERENCES xianyu_account(id)
);

-- 创建商品配置表索引
CREATE INDEX IF NOT EXISTS idx_goods_config_account_id ON xianyu_goods_config(xianyu_account_id);
CREATE INDEX IF NOT EXISTS idx_goods_config_xy_goods_id ON xianyu_goods_config(xy_goods_id);
CREATE UNIQUE INDEX IF NOT EXISTS idx_goods_config_unique ON xianyu_goods_config(xianyu_account_id, xy_goods_id);

-- 创建商品配置表更新时间触发器
CREATE TRIGGER IF NOT EXISTS update_xianyu_goods_config_time
AFTER UPDATE ON xianyu_goods_config
BEGIN
    UPDATE xianyu_goods_config SET update_time = CURRENT_TIMESTAMP WHERE id = NEW.id;
END;
-- 商品自动发货配置表
CREATE TABLE IF NOT EXISTS xianyu_goods_auto_delivery_config (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    xianyu_account_id BIGINT NOT NULL,                -- 闲鱼账号ID
    xianyu_goods_id BIGINT,                           -- 本地闲鱼商品ID
    xy_goods_id VARCHAR(100) NOT NULL,                -- 闲鱼的商品ID
    delivery_mode TINYINT DEFAULT 1,                  -- 发货模式：1-自动发货，2-卡密发货，3-自定义发货
    sku_id VARCHAR(32),                              -- SKU ID，NULL表示商品级别配置（无SKU或默认）
    sku_name VARCHAR(200),                            -- SKU名称，如"新号"、"30级"
    auto_delivery_content TEXT,                       -- 自动发货的文本内容
    kami_config_ids TEXT,                             -- 卡密发货：绑定的卡密配置ID列表（逗号分隔）
    kami_delivery_template TEXT,                      -- 卡密发货文案模板，使用{kmKey}占位符替换卡密内容
    auto_delivery_image_url TEXT,                     -- 自动发货图片URL
    auto_confirm_shipment TINYINT DEFAULT 0,          -- 自动确认发货开关：0-关闭，1-开启
    rag_delay_seconds INTEGER DEFAULT 15,             -- 自动回复延时秒数（RAG回复延时）
    create_time DATETIME DEFAULT (datetime('now', 'localtime')),   -- 创建时间
    update_time DATETIME DEFAULT (datetime('now', 'localtime')),   -- 更新时间
    FOREIGN KEY (xianyu_account_id) REFERENCES xianyu_account(id)
);

-- 创建自动发货配置表索引
CREATE INDEX IF NOT EXISTS idx_auto_delivery_config_account_id ON xianyu_goods_auto_delivery_config(xianyu_account_id);
CREATE INDEX IF NOT EXISTS idx_auto_delivery_config_xy_goods_id ON xianyu_goods_auto_delivery_config(xy_goods_id);
DROP INDEX IF EXISTS idx_auto_delivery_config_unique;
UPDATE xianyu_goods_auto_delivery_config SET sku_id = NULL WHERE sku_id = '';
CREATE UNIQUE INDEX IF NOT EXISTS idx_auto_delivery_config_unique_v2 ON xianyu_goods_auto_delivery_config(xianyu_account_id, xy_goods_id, COALESCE(sku_id, ''));

-- 创建自动发货配置表更新时间触发器
CREATE TRIGGER IF NOT EXISTS update_xianyu_goods_auto_delivery_config_time
AFTER UPDATE ON xianyu_goods_auto_delivery_config
BEGIN
    UPDATE xianyu_goods_auto_delivery_config SET update_time = CURRENT_TIMESTAMP WHERE id = NEW.id;
END;
-- 商品订单表
CREATE TABLE IF NOT EXISTS xianyu_goods_order (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    xianyu_account_id BIGINT NOT NULL,                -- 闲鱼账号ID
    xianyu_goods_id BIGINT,                           -- 本地闲鱼商品ID
    xy_goods_id VARCHAR(100) NOT NULL,                -- 闲鱼的商品ID
    pnm_id VARCHAR(100) NOT NULL,                     -- 消息pnmid，用于防止重复
    order_id VARCHAR(100),                            -- 订单ID
    buyer_user_id VARCHAR(100),                       -- 买家用户ID
    buyer_user_name VARCHAR(256),                     -- 买家用户名
    sid VARCHAR(200),                                 -- 会话ID（用于WebSocket发送消息的cid）
    content TEXT,                                     -- 发货消息内容
    state TINYINT DEFAULT 0,                          -- 发货是否成功: 1-成功, 0-待发货, -1-失败
    fail_reason VARCHAR(500),                         -- 失败理由
    confirm_state TINYINT DEFAULT 0,                  -- 确认发货状态: 0-未确认, 1-已确认
    create_time DATETIME DEFAULT (datetime('now', 'localtime')),  -- 创建时间(本地时间)
    goods_title VARCHAR(256),                        -- 商品标题
    sku_name VARCHAR(200),                           -- SKU名称，如"新号"、"30级"
    order_create_time VARCHAR(50),                   -- 下单时间
    pay_success_time VARCHAR(50),                    -- 付款时间
    consign_time VARCHAR(50),                        -- 发货时间
    total_price VARCHAR(20),                         -- 订单金额
    buy_num INTEGER,                                 -- 购买数量
    FOREIGN KEY (xianyu_account_id) REFERENCES xianyu_account(id)
);

-- 创建订单表索引
CREATE INDEX IF NOT EXISTS idx_goods_order_account_id ON xianyu_goods_order(xianyu_account_id);
CREATE INDEX IF NOT EXISTS idx_goods_order_xy_goods_id ON xianyu_goods_order(xy_goods_id);
CREATE INDEX IF NOT EXISTS idx_goods_order_state ON xianyu_goods_order(state);
CREATE INDEX IF NOT EXISTS idx_goods_order_create_time ON xianyu_goods_order(create_time);
CREATE INDEX IF NOT EXISTS idx_goods_order_pnm_id ON xianyu_goods_order(pnm_id);
CREATE INDEX IF NOT EXISTS idx_goods_order_order_id ON xianyu_goods_order(order_id);

-- 创建唯一索引，防止同一消息重复
CREATE UNIQUE INDEX IF NOT EXISTS idx_goods_order_unique 
ON xianyu_goods_order(xianyu_account_id, pnm_id);

-- 商品自动回复记录表
CREATE TABLE IF NOT EXISTS xianyu_goods_auto_reply_record (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    xianyu_account_id BIGINT NOT NULL,                -- 闲鱼账号ID
    xianyu_goods_id BIGINT,                           -- 本地闲鱼商品ID
    xy_goods_id VARCHAR(100) NOT NULL,                -- 闲鱼的商品ID
    s_id VARCHAR(100),                                -- 会话ID（用于延时任务去重）
    pnm_id VARCHAR(100),                              -- 触发回复的消息pnmId
    buyer_user_id VARCHAR(100),                       -- 买家用户ID
    buyer_user_name VARCHAR(200),                     -- 买家用户名
    buyer_message TEXT,                               -- 买家消息内容
    reply_content TEXT,                               -- 回复消息内容
    reply_type TINYINT DEFAULT 1,                     -- 回复类型：1-关键词匹配，2-RAG智能回复
    matched_keyword VARCHAR(200),                     -- 匹配的关键词
    trigger_context TEXT,                             -- 触发上下文JSON（包含触发消息列表和RAG命中资料列表）
    state TINYINT DEFAULT 0,                          -- 状态：0-待回复，1-成功，-1-失败
    create_time DATETIME DEFAULT (datetime('now', 'localtime')),   -- 创建时间
    FOREIGN KEY (xianyu_account_id) REFERENCES xianyu_account(id)
);

-- 创建自动回复记录表索引
CREATE INDEX IF NOT EXISTS idx_auto_reply_record_account_id ON xianyu_goods_auto_reply_record(xianyu_account_id);
CREATE INDEX IF NOT EXISTS idx_auto_reply_record_xy_goods_id ON xianyu_goods_auto_reply_record(xy_goods_id);
CREATE INDEX IF NOT EXISTS idx_auto_reply_record_state ON xianyu_goods_auto_reply_record(state);
CREATE INDEX IF NOT EXISTS idx_auto_reply_record_create_time ON xianyu_goods_auto_reply_record(create_time);
CREATE INDEX IF NOT EXISTS idx_auto_reply_record_s_id ON xianyu_goods_auto_reply_record(s_id);
CREATE INDEX IF NOT EXISTS idx_auto_reply_record_pnm_id ON xianyu_goods_auto_reply_record(pnm_id);
-- 创建唯一索引，防止同一会话重复回复（用于延时任务去重）
CREATE UNIQUE INDEX IF NOT EXISTS idx_auto_reply_record_unique 
ON xianyu_goods_auto_reply_record(xianyu_account_id, s_id, pnm_id);


-- 操作日志表
CREATE TABLE IF NOT EXISTS xianyu_operation_log (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    xianyu_account_id BIGINT,                        -- 账号ID
    operation_type VARCHAR(50),                      -- 操作类型
    operation_module VARCHAR(100),                   -- 操作模块
    operation_desc VARCHAR(500),                     -- 操作描述
    operation_status TINYINT,                        -- 操作状态：1-成功，0-失败，2-部分成功
    target_type VARCHAR(50),                         -- 目标类型
    target_id VARCHAR(100),                          -- 目标ID
    request_params TEXT,                             -- 请求参数（JSON格式）
    response_result TEXT,                            -- 响应结果（JSON格式）
    error_message TEXT,                              -- 错误信息
    ip_address VARCHAR(50),                          -- IP地址
    user_agent VARCHAR(500),                         -- 浏览器UA
    duration_ms INTEGER,                             -- 操作耗时（毫秒）
    create_time BIGINT,                              -- 创建时间（时间戳，毫秒）
    FOREIGN KEY (xianyu_account_id) REFERENCES xianyu_account(id)
);

-- 创建操作日志表索引
CREATE INDEX IF NOT EXISTS idx_operation_log_account_id ON xianyu_operation_log(xianyu_account_id);
CREATE INDEX IF NOT EXISTS idx_operation_log_type ON xianyu_operation_log(operation_type);
CREATE INDEX IF NOT EXISTS idx_operation_log_status ON xianyu_operation_log(operation_status);
CREATE INDEX IF NOT EXISTS idx_operation_log_create_time ON xianyu_operation_log(create_time);

-- 系统配置表
CREATE TABLE IF NOT EXISTS xianyu_sys_setting (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    setting_key VARCHAR(100) NOT NULL UNIQUE,              -- 配置键
    setting_value TEXT,                                     -- 配置值
    setting_desc VARCHAR(500),                              -- 配置描述
    created_time DATETIME DEFAULT (datetime('now', 'localtime')),  -- 创建时间
    updated_time DATETIME DEFAULT (datetime('now', 'localtime'))   -- 更新时间
);

-- 创建系统配置表索引
CREATE UNIQUE INDEX IF NOT EXISTS idx_sys_setting_key ON xianyu_sys_setting(setting_key);

-- 创建系统配置表更新时间触发器
CREATE TRIGGER IF NOT EXISTS update_xianyu_sys_setting_time
AFTER UPDATE ON xianyu_sys_setting
BEGIN
    UPDATE xianyu_sys_setting SET updated_time = CURRENT_TIMESTAMP WHERE id = NEW.id;
END;
-- 初始化系统配置数据
INSERT OR IGNORE INTO xianyu_sys_setting (setting_key, setting_value, setting_desc)
VALUES ('sys_prompt', '你是一个闲鱼卖家，你叫肥极喵，不要回复的像AI，简短回答
参考相关信息回答,不要乱回答,不知道就换不同语气回复提示用户详细点询问', 'AI智能回复的系统提示词');

-- AI API Key配置（初始为空，用户在前端设置页面配置后生效）
INSERT OR IGNORE INTO xianyu_sys_setting (setting_key, setting_value, setting_desc)
VALUES ('ai_api_key', '', 'AI服务的API Key（配置后立即生效，无需重启）');

-- AI API Base URL配置
INSERT OR IGNORE INTO xianyu_sys_setting (setting_key, setting_value, setting_desc)
VALUES ('ai_base_url', 'https://dashscope.aliyuncs.com/compatible-mode', 'AI服务的API Base URL');

-- AI 模型配置
INSERT OR IGNORE INTO xianyu_sys_setting (setting_key, setting_value, setting_desc)
VALUES ('ai_model', 'deepseek-v3', 'AI对话模型名称');

-- 邮件通知开关配置
INSERT OR IGNORE INTO xianyu_sys_setting (setting_key, setting_value, setting_desc)
VALUES ('email_notify_ws_disconnect_enabled', '0', 'WebSocket断连邮件通知开关：0-关闭，1-开启');

INSERT OR IGNORE INTO xianyu_sys_setting (setting_key, setting_value, setting_desc)
VALUES ('email_notify_cookie_expire_enabled', '0', 'Cookie过期邮件通知开关：0-关闭，1-开启');

-- 卡密配置表
CREATE TABLE IF NOT EXISTS xianyu_kami_config (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    xianyu_account_id BIGINT NOT NULL,                -- 闲鱼账号ID
    alias_name VARCHAR(200),                          -- 别名
    alert_enabled TINYINT DEFAULT 0,                  -- 预警开关：0-关闭，1-开启
    alert_threshold_type TINYINT DEFAULT 1,           -- 预警阈值类型：1-数量，2-百分比
    alert_threshold_value INTEGER DEFAULT 10,         -- 预警阈值数值
    alert_email VARCHAR(200),                         -- 预警接收邮箱
    total_count INTEGER DEFAULT 0,                    -- 卡密总数（冗余计数，方便查询）
    used_count INTEGER DEFAULT 0,                     -- 已使用数量（冗余计数）
    create_time DATETIME DEFAULT (datetime('now', 'localtime')),
    update_time DATETIME DEFAULT (datetime('now', 'localtime')),
    FOREIGN KEY (xianyu_account_id) REFERENCES xianyu_account(id)
);

CREATE INDEX IF NOT EXISTS idx_kami_config_account_id ON xianyu_kami_config(xianyu_account_id);

CREATE TRIGGER IF NOT EXISTS update_xianyu_kami_config_time
AFTER UPDATE ON xianyu_kami_config
BEGIN
    UPDATE xianyu_kami_config SET update_time = CURRENT_TIMESTAMP WHERE id = NEW.id;
END;

-- 卡密明细表
CREATE TABLE IF NOT EXISTS xianyu_kami_item (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    kami_config_id BIGINT NOT NULL,                   -- 关联卡密配置ID
    kami_content TEXT NOT NULL,                        -- 卡密内容
    status TINYINT DEFAULT 0,                         -- 状态：0-未使用，1-已使用
    order_id VARCHAR(100),                            -- 使用该卡密的订单ID
    used_time DATETIME,                               -- 使用时间
    sort_order INTEGER DEFAULT 0,                     -- 排序号（顺序发货时使用）
    create_time DATETIME DEFAULT (datetime('now', 'localtime')),
    FOREIGN KEY (kami_config_id) REFERENCES xianyu_kami_config(id)
);

CREATE INDEX IF NOT EXISTS idx_kami_item_config_id ON xianyu_kami_item(kami_config_id);
CREATE INDEX IF NOT EXISTS idx_kami_item_status ON xianyu_kami_item(status);
CREATE INDEX IF NOT EXISTS idx_kami_item_config_status ON xianyu_kami_item(kami_config_id, status);

-- 卡密使用记录表
CREATE TABLE IF NOT EXISTS xianyu_kami_usage_record (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    kami_config_id BIGINT NOT NULL,                   -- 关联卡密配置ID
    kami_item_id BIGINT NOT NULL,                     -- 关联卡密明细ID
    xianyu_account_id BIGINT NOT NULL,                -- 闲鱼账号ID
    xy_goods_id VARCHAR(100),                         -- 闲鱼商品ID
    order_id VARCHAR(100),                            -- 订单ID
    buyer_user_id VARCHAR(100),                       -- 买家用户ID
    buyer_user_name VARCHAR(256),                     -- 买家用户名
    kami_content TEXT NOT NULL,                        -- 发出的卡密内容
    create_time DATETIME DEFAULT (datetime('now', 'localtime')),
    FOREIGN KEY (kami_config_id) REFERENCES xianyu_kami_config(id),
    FOREIGN KEY (kami_item_id) REFERENCES xianyu_kami_item(id)
);

CREATE INDEX IF NOT EXISTS idx_kami_usage_config_id ON xianyu_kami_usage_record(kami_config_id);
CREATE INDEX IF NOT EXISTS idx_kami_usage_order_id ON xianyu_kami_usage_record(order_id);
CREATE INDEX IF NOT EXISTS idx_kami_usage_account_id ON xianyu_kami_usage_record(xianyu_account_id);
CREATE UNIQUE INDEX IF NOT EXISTS idx_kami_usage_unique ON xianyu_kami_usage_record(kami_item_id, order_id);

-- 商品关键词回复规则表
CREATE TABLE IF NOT EXISTS xianyu_keyword_reply_rule (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    xianyu_account_id BIGINT NOT NULL,                -- 闲鱼账号ID
    xy_goods_id VARCHAR(100) NOT NULL,                -- 闲鱼的商品ID
    keyword VARCHAR(200) NOT NULL,                    -- 匹配关键词
    match_mode INTEGER DEFAULT 1,                     -- 匹配模式: 1=模糊匹配, 2=精准匹配
    is_fallback INTEGER DEFAULT 0,                    -- 是否为未匹配兜底规则: 0=否, 1=是
    create_time DATETIME DEFAULT (datetime('now', 'localtime')),
    FOREIGN KEY (xianyu_account_id) REFERENCES xianyu_account(id)
);

CREATE INDEX IF NOT EXISTS idx_keyword_rule_account_id ON xianyu_keyword_reply_rule(xianyu_account_id);
CREATE INDEX IF NOT EXISTS idx_keyword_rule_goods_id ON xianyu_keyword_reply_rule(xy_goods_id);
CREATE UNIQUE INDEX IF NOT EXISTS idx_keyword_rule_unique ON xianyu_keyword_reply_rule(xianyu_account_id, xy_goods_id, keyword) WHERE is_fallback = 0;

-- 商品关键词回复内容表
CREATE TABLE IF NOT EXISTS xianyu_keyword_reply_content (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    rule_id BIGINT NOT NULL,                          -- 关联关键词规则ID
    reply_text TEXT,                                  -- 回复文本内容
    reply_image_url TEXT,                             -- 回复图片URL
    create_time DATETIME DEFAULT (datetime('now', 'localtime')),
    FOREIGN KEY (rule_id) REFERENCES xianyu_keyword_reply_rule(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_keyword_content_rule_id ON xianyu_keyword_reply_content(rule_id);

-- 商品SKU表
CREATE TABLE IF NOT EXISTS xianyu_goods_sku (
    id VARCHAR(32) PRIMARY KEY,                      -- 表ID
    xy_goods_id VARCHAR(100) NOT NULL,               -- 闲鱼商品ID
    sku_id VARCHAR(32),                              -- 闲鱼SKU ID，无SKU时为NULL
    price INTEGER,                                   -- SKU价格（分）
    quantity INTEGER DEFAULT 0,                      -- SKU库存数量
    property_text VARCHAR(500),                      -- SKU属性文本，如"等级:新号"
    property_id INTEGER,                             -- 属性ID
    value_id INTEGER,                                -- 属性值ID
    value_text VARCHAR(200),                         -- 属性值文本，如"新号"、"30级"
    property_sort_order INTEGER DEFAULT 0,           -- 属性排序
    value_sort_order INTEGER DEFAULT 0,              -- 属性值排序
    features TEXT,                                   -- SKU特征JSON
    xianyu_account_id BIGINT,                        -- 关联的闲鱼账号ID
    created_time DATETIME DEFAULT (datetime('now', 'localtime')),
    updated_time DATETIME DEFAULT (datetime('now', 'localtime')),
    FOREIGN KEY (xianyu_account_id) REFERENCES xianyu_account(id)
);

CREATE INDEX IF NOT EXISTS idx_goods_sku_xy_goods_id ON xianyu_goods_sku(xy_goods_id);
CREATE INDEX IF NOT EXISTS idx_goods_sku_sku_id ON xianyu_goods_sku(sku_id);
CREATE UNIQUE INDEX IF NOT EXISTS idx_goods_sku_unique ON xianyu_goods_sku(xy_goods_id, sku_id);

CREATE TRIGGER IF NOT EXISTS update_xianyu_goods_sku_time
AFTER UPDATE ON xianyu_goods_sku
BEGIN
    UPDATE xianyu_goods_sku SET updated_time = CURRENT_TIMESTAMP WHERE id = NEW.id;
END;

-- 商品SKU属性维度表
CREATE TABLE IF NOT EXISTS xianyu_goods_sku_property (
    id VARCHAR(32) PRIMARY KEY,
    xy_goods_id VARCHAR(100) NOT NULL,
    property_id INTEGER NOT NULL,
    property_text VARCHAR(200) NOT NULL,
    property_sort_order INTEGER DEFAULT 0,
    value_id INTEGER NOT NULL,
    value_text VARCHAR(200) NOT NULL,
    value_sort_order INTEGER DEFAULT 0,
    xianyu_account_id BIGINT,
    created_time DATETIME DEFAULT (datetime('now', 'localtime')),
    updated_time DATETIME DEFAULT (datetime('now', 'localtime'))
);

CREATE INDEX IF NOT EXISTS idx_sku_property_goods_id ON xianyu_goods_sku_property(xy_goods_id);
CREATE UNIQUE INDEX IF NOT EXISTS idx_sku_property_unique ON xianyu_goods_sku_property(xy_goods_id, property_id, value_id);

CREATE TRIGGER IF NOT EXISTS update_xianyu_goods_sku_property_time
AFTER UPDATE ON xianyu_goods_sku_property
BEGIN
    UPDATE xianyu_goods_sku_property SET updated_time = CURRENT_TIMESTAMP WHERE id = NEW.id;
END;

-- 人工干预记录表
CREATE TABLE IF NOT EXISTS xianyu_human_intervention_record (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    xianyu_account_id BIGINT NOT NULL,
    xy_goods_id VARCHAR(100) NOT NULL,
    s_id VARCHAR(200) NOT NULL,
    end_time DATETIME NOT NULL,
    created_time DATETIME DEFAULT (datetime('now', 'localtime'))
);

CREATE INDEX IF NOT EXISTS idx_human_intervention_s_id ON xianyu_human_intervention_record(s_id);
CREATE INDEX IF NOT EXISTS idx_human_intervention_end_time ON xianyu_human_intervention_record(end_time);

-- =============================================================
-- Claude 技能相关表
-- =============================================================

-- 技能目录表
CREATE TABLE IF NOT EXISTS xianyu_claude_skill (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    skill_code VARCHAR(64) NOT NULL UNIQUE,
    skill_name VARCHAR(128) NOT NULL,
    skill_type TINYINT NOT NULL DEFAULT 1,
    description TEXT,
    system_prompt TEXT NOT NULL DEFAULT '',
    tool_definitions TEXT,
    tool_config TEXT,
    default_model VARCHAR(64),
    max_tool_calls INT DEFAULT 10,
    max_session_messages INT DEFAULT 30,
    enabled TINYINT DEFAULT 1,
    is_builtin TINYINT DEFAULT 0,
    sort_order INT DEFAULT 0,
    create_time DATETIME DEFAULT (datetime('now', 'localtime')),
    update_time DATETIME DEFAULT (datetime('now', 'localtime'))
);

CREATE INDEX IF NOT EXISTS idx_claude_skill_type ON xianyu_claude_skill(skill_type);

-- 商品 ↔ 技能绑定表
CREATE TABLE IF NOT EXISTS xianyu_goods_skill_binding (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    xianyu_account_id BIGINT NOT NULL,
    xianyu_goods_id BIGINT,
    xy_goods_id VARCHAR(100) NOT NULL,
    skill_id BIGINT NOT NULL,
    priority INT DEFAULT 0,
    enabled TINYINT DEFAULT 1,
    extra_config TEXT,
    create_time DATETIME DEFAULT (datetime('now', 'localtime')),
    update_time DATETIME DEFAULT (datetime('now', 'localtime')),
    FOREIGN KEY (xianyu_account_id) REFERENCES xianyu_account(id),
    FOREIGN KEY (skill_id) REFERENCES xianyu_claude_skill(id)
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_goods_skill_binding_unique
    ON xianyu_goods_skill_binding(xianyu_account_id, xy_goods_id, skill_id);
CREATE INDEX IF NOT EXISTS idx_goods_skill_binding_goods
    ON xianyu_goods_skill_binding(xy_goods_id);

-- Claude 会话主表
CREATE TABLE IF NOT EXISTS xianyu_claude_session (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    session_key VARCHAR(200) NOT NULL UNIQUE,
    xianyu_account_id BIGINT NOT NULL,
    xy_goods_id VARCHAR(100) NOT NULL,
    buyer_user_id VARCHAR(100) NOT NULL,
    skill_id BIGINT NOT NULL,
    skill_code VARCHAR(64) NOT NULL,
    message_count INT DEFAULT 0,
    token_estimate INT DEFAULT 0,
    compressed_at DATETIME,
    last_active_at DATETIME NOT NULL,
    created_at DATETIME DEFAULT (datetime('now', 'localtime')),
    FOREIGN KEY (skill_id) REFERENCES xianyu_claude_skill(id)
);

CREATE INDEX IF NOT EXISTS idx_claude_session_buyer
    ON xianyu_claude_session(buyer_user_id);
CREATE INDEX IF NOT EXISTS idx_claude_session_last_active
    ON xianyu_claude_session(last_active_at);

-- Claude 会话消息明细表
CREATE TABLE IF NOT EXISTS xianyu_claude_session_message (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    session_id BIGINT NOT NULL,
    role VARCHAR(20) NOT NULL,
    content TEXT,
    tool_call_id VARCHAR(64),
    tool_name VARCHAR(64),
    token_estimate INT DEFAULT 0,
    created_at DATETIME DEFAULT (datetime('now', 'localtime')),
    FOREIGN KEY (session_id) REFERENCES xianyu_claude_session(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_session_message_session
    ON xianyu_claude_session_message(session_id, id);

-- 内置技能 seed（skill_type: 1=TOOL_CALL, 2=CLAUDE_CODE, 3=PLAIN_TEXT）
INSERT OR IGNORE INTO xianyu_claude_skill
(skill_code, skill_name, skill_type, description, system_prompt, tool_definitions, tool_config, default_model, max_tool_calls, max_session_messages, enabled, is_builtin, sort_order)
VALUES
('plain_text_qa', '纯文本问答', 3, '无工具，仅文本回答', '你是一个专业的电商顾问助手，专注于短视频带货领域。你需要根据买家提供的商品信息和服务范围，准确、专业地回答问题。对于超出服务范围的问题，请礼貌告知买家。回复要简洁、口语化，像真人聊天，不要生硬。', NULL, NULL, 'claude-3-5-sonnet', 0, 30, 1, 1, 50),
('python_exec', '代码执行助手', 1, '用 Python 沙箱执行代码（如数据处理、计算、文件生成等）', '你是一个专业的 Python 编程助手。你需要根据买家的需求生成 Python 代码，并在沙箱中执行返回结果。只允许使用标准库：math, json, re, statistics, datetime, collections, itertools, functools, random, hashlib, base64, urllib.parse, textwrap。禁止任何文件操作、网络请求、子进程。生成的代码必须是纯计算逻辑。回复格式：先简短说明要做什么，然后展示执行结果。', '[{"type":"function","function":{"name":"python_exec","description":"在沙箱中执行 Python 代码","parameters":{"type":"object","properties":{"code":{"type":"string","description":"要执行的 Python 代码（纯计算，不允许文件/网络/子进程操作）"}},"required":["code"]}}}', '{"sandbox_timeout_ms":10000,"sandbox_max_output_bytes":4096}', 'claude-3-5-sonnet', 10, 30, 0, 1, 20),
('web_search', '联网搜索助手', 1, '搜索互联网获取最新信息（如竞品分析、价格行情、行业动态等）', '你是一个专业的联网搜索助手。你需要根据买家的搜索需求，调用搜索工具获取最新信息，然后整理成简洁、有价值的回答。如果搜索失败，请如实告知买家。回复要专业、有条理。', '[{"type":"function","function":{"name":"web_search","description":"搜索互联网获取最新信息","parameters":{"type":"object","properties":{"query":{"type":"string","description":"搜索关键词"}},"required":["query"]}}}', '{"search_endpoint":"{web_search_endpoint}","max_results":5}', 'claude-3-5-sonnet', 5, 20, 0, 1, 30),
('image_gen', '图片生成助手', 1, '根据描述生成商品场景图、营销图、产品图等', '你是一个专业的图片生成助手。你需要根据买家的图片生成需求，调用图片生成工具创建图片。生成完成后，通过闲鱼发送图片给买家。描述要具体、详细，包括主体、背景、风格、颜色等要素。', '[{"type":"function","function":{"name":"image_gen","description":"根据文字描述生成图片","parameters":{"type":"object","properties":{"prompt":{"type":"string","description":"图片生成的详细描述，包括主体、场景、风格、颜色等要素"}},"required":["prompt"]}}}', '{"image_gen_endpoint":"{image_gen_endpoint}"}', 'claude-3-5-sonnet', 3, 20, 0, 1, 40),
('file_read', '文件读取助手', 1, '读取买家上传的 Excel/CSV/文档并分析处理', '你是一个专业的文件分析助手。你需要根据买家上传的文件，回答关于文件内容的问题。如果买家询问文件中的具体数据、统计结果，你应该调用文件读取工具获取完整内容再分析。回复要专业、准确。', '[{"type":"function","function":{"name":"file_read","description":"读取买家上传的文件内容","parameters":{"type":"object","properties":{"path":{"type":"string","description":"文件相对路径（相对于上传目录）"},"max_bytes":{"type":"integer","description":"最大读取字节数，默认4096"}},"required":["path"]}}}', '{"tool_endpoint":"{file_read_endpoint}"}', 'claude-3-5-sonnet', 5, 30, 0, 1, 10),
('claude_code_orc', 'Claude Code 编排', 2, '多步多工具组合任务，适合复杂需求（如批量数据处理 + 生成报告）', '你是一个 Claude Code 编排助手。你需要根据买家的复杂需求，协调多个工具（代码执行、文件读取、网络搜索等）逐步完成任务。每一步都要清楚告知买家当前在做什么，最终交付完整结果。回复要有条理、有进度感。', '[]', '{}', 'claude-3-5-sonnet', 20, 50, 0, 1, 5);

-- Claude CLI session 映射（1 买家 × 1 商品 = 1 个 Claude CLI 会话）
CREATE TABLE IF NOT EXISTS xianyu_claude_cli_session (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    xianyu_account_id BIGINT NOT NULL,
    xy_goods_id VARCHAR(100) NOT NULL,
    buyer_user_id VARCHAR(100) NOT NULL,
    claude_session_id VARCHAR(100) NOT NULL,
    working_dir VARCHAR(500),
    last_active_at DATETIME NOT NULL,
    message_count INT DEFAULT 0,
    state INT DEFAULT 1,                  -- 1=active, 0=closed
    created_at DATETIME DEFAULT (datetime('now', 'localtime')),
    FOREIGN KEY (xianyu_account_id) REFERENCES xianyu_account(id)
);
CREATE UNIQUE INDEX IF NOT EXISTS idx_cli_session_unique
    ON xianyu_claude_cli_session(xianyu_account_id, xy_goods_id, buyer_user_id);
CREATE INDEX IF NOT EXISTS idx_cli_session_last_active
    ON xianyu_claude_cli_session(last_active_at);

-- Claude CLI 设置开关
INSERT OR IGNORE INTO xianyu_sys_setting (setting_key, setting_value, setting_desc)
VALUES ('claude_use_cli', '0', '是否使用容器内 Claude Code CLI 处理买家消息（1=启用，0=走原 Spring AI 通道）');

-- 买家 CLI 绑定（web 闲鱼不支持订单查询，改成后台手动绑定）
INSERT OR IGNORE INTO xianyu_sys_setting (setting_key, setting_value, setting_desc)
VALUES ('buyer_cli_bindings', '[]', '买家 CLI 绑定（JSON 数组），格式：[{"accountId":1,"xyGoodsId":"...","buyerUserId":"...","buyerUserName":"...","enabled":1,"note":"..."}]');

-- Anthropic API 渠道（Java HTTP/SSE 直调，替代跑不起来的 Bun binary）
INSERT OR IGNORE INTO xianyu_sys_setting (setting_key, setting_value, setting_desc)
VALUES ('anthropic_base_url', '', 'Anthropic API base URL（如 https://api.anthropic.com 或 OpenAI 兼容代理）');
INSERT OR IGNORE INTO xianyu_sys_setting (setting_key, setting_value, setting_desc)
VALUES ('anthropic_api_key', '', 'Anthropic API key（用作 x-api-key header）');
INSERT OR IGNORE INTO xianyu_sys_setting (setting_key, setting_value, setting_desc)
VALUES ('anthropic_model', 'claude-sonnet-5', '默认模型（按代理支持填写，如 claude-sonnet-5 / claude-3-5-sonnet-20241022）');
INSERT OR IGNORE INTO xianyu_sys_setting (setting_key, setting_value, setting_desc)
VALUES ('anthropic_protocol', 'anthropic', 'API 协议：anthropic（POST /v1/messages） 或 openai（POST /v1/chat/completions）');
INSERT OR IGNORE INTO xianyu_sys_setting (setting_key, setting_value, setting_desc)
VALUES ('anthropic_max_tokens', '4096', '单次回复最大 token 数');
INSERT OR IGNORE INTO xianyu_sys_setting (setting_key, setting_value, setting_desc)
VALUES ('anthropic_request_timeout_seconds', '120', '单次 API 调用超时（秒）');

-- Claude 售后默认 system prompt（CLI 模式 cfg=null 时使用；空 = 走内置默认）
INSERT OR IGNORE INTO xianyu_sys_setting (setting_key, setting_value, setting_desc)
VALUES ('claude_default_system_prompt', '', 'Claude 售后默认 system prompt（CLI 模式无 skill 时注入；空=用内置默认）');


