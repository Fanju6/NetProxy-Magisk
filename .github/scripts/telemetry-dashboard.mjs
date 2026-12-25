// 生成 PostHog 原生模板，不连接项目或读取管理密钥。
const tiles = []
let desktop = 0, mobile = 0
function row(height, ...items) {
  const w = 12 / items.length
  for (const [index, item] of items.entries()) {
    tiles.push({
      ...item,
      layouts: {
        sm: { x: index * w, y: desktop, w, h: height },
        xs: { x: 0, y: mobile, w: 1, h: height },
      },
    })
    mobile += height
  }
  desktop += height
}
function section(body) {
  row(1, { type: 'TEXT', transparent_background: true, body: '## ' + body })
}

// PostHog 包含起始日和今天，回溯 29 天恰好是 30 个自然日。
const dateRange = { date_from: '-29d' }
function insight(name, query, display = 'ActionsTable', chartSettings) {
  const source = { kind: 'HogQLQuery', query }
  if (query.includes('{filters}')) source.filters = { dateRange }
  const tableSettings = display === 'BoldNumber' && chartSettings ? { columns: chartSettings.yAxis } : undefined
  return { type: 'INSIGHT', name, query: { kind: 'DataVisualizationNode', display, chartSettings, tableSettings, source } }
}
const colors = { Android: '#12956E', Windows: '#2874DF', Linux: '#D97706', 新增: '#2874DF', 成功: '#12956E', 失败: '#D6484D' }
function daily(name, query, series, display = 'ActionsLineGraph') {
  return insight(name, query + ' GROUP BY day ORDER BY day', display, {
    xAxis: { column: 'day' },
    yAxis: series.map(column => ({ column, settings: { display: { color: colors[column] } } })),
    showLegend: series.length > 1,
  })
}

const day = "toDate(timestamp, 'Asia/Shanghai')"
const today = "toDate(now(), 'Asia/Shanghai')"
const events = 'FROM events WHERE timestamp <= now() AND '
const filtered = events + '{filters} AND '
const active = "event IN ('device_active', 'module_active')"
const v9 = "event = 'device_active'"
const platform = "if(event = 'module_active', 'android', properties.platform)"
const version = 'coalesce(properties.version, properties.module_version)'
const build = 'coalesce(properties.build, properties.module_version_code)'
function labels(field, values, fallback = "'未知'") {
  return `CASE ${field} ${Object.entries(values).map(([k, v]) => `WHEN '${k}' THEN '${v}'`).join(' ')} ELSE ${fallback} END`
}
const systems = { android: 'Android', windows: 'Windows', linux: 'Linux' }
const system = labels(platform, systems)
const onAndroid = active + ' AND ' + platform + " = 'android'"

// 一台设备在窗口内可能升级或切换设置。整行取同一条活跃记录，不能把旧值补到缺失字段上。
function latest(fields, where = active) {
  return `(SELECT argMax(tuple(${fields.join(', ')}), timestamp) AS s
    ${filtered}${where} GROUP BY distinct_id)`
}
const share = "concat(toString(round(100.0 * count() / sum(count()) OVER (), 1)), '%')"
function distribution(name, field, where = active) {
  return insight(name, `SELECT concat(coalesce(nullIf(toString(s.1), ''), '未上报'), ' · ', ${share}) AS "分类",
    count() AS "设备" FROM ${latest([field], where)} GROUP BY s.1 ORDER BY 2 DESC`, 'ActionsBarValue', {
    xAxis: { column: '分类' }, yAxis: [{ column: '设备' }], showValuesOnSeries: true,
  })
}
function devices(name, days) {
  const period = days ? ` AND ${day} >= ${today} - ${days - 1}` : ''
  return insight(name, `SELECT uniqExact(distinct_id) AS "设备" ${events}${active}${period}`, 'BoldNumber')
}

section('活跃设备')
row(2, devices('今日活跃', 1), devices('近 7 天活跃', 7), devices('近 30 天活跃', 30), devices('累计活跃', 0))
row(3,
  daily('Android · 每日活跃', `SELECT ${day} AS day, uniqExact(distinct_id) AS Android
    ${filtered}${onAndroid}`, ['Android']),
  daily('桌面端 · 每日活跃', `SELECT ${day} AS day,
    uniqExactIf(distinct_id, properties.platform = 'windows') AS Windows,
    uniqExactIf(distinct_id, properties.platform = 'linux') AS Linux
    ${filtered}${v9} AND properties.platform IN ('windows', 'linux')`, ['Windows', 'Linux']),
  insight('平台分布', `SELECT s.1 AS "平台", count() AS "活跃设备", ${share} AS "占比",
    countIf(s.2 = 'device_active') AS "最近为 V9" FROM ${latest([system, 'event'])} GROUP BY s.1 ORDER BY 2 DESC`))
row(4,
  daily('每日首次活跃设备', `SELECT ${day} AS day, uniqExact(distinct_id) AS "新增"
    ${filtered}${active} AND (distinct_id, ${day}) IN
    (SELECT distinct_id, min(${day}) ${events}${active} GROUP BY distinct_id)`, ['新增'], 'ActionsBar'),
  distribution('版本分布', version))
row(4, insight('版本与构建', `SELECT concat(s.1, ' #', s.2) AS "版本", s.3 AS "平台", count() AS "设备",
    s.4 AS "渠道", s.5 AS "架构", s.6 AS "sing-box" FROM ${latest([version, build, system,
      labels('properties.channel', { release: '正式版', nightly: '测试版' }, "'未上报'"),
      'properties.arch', 'properties.core_version'])}
    GROUP BY 1,2,4,5,6 ORDER BY 3 DESC LIMIT 500`))

section('核心稳定性 · V9')
const starts = filtered + "event = 'core_start' AND properties.result IN ('success', 'failure')"
const success = "properties.result = 'success'"
const rate = `round(100.0 * countIf(${success}) / nullIf(count(), 0), 1)`
const stage = labels('properties.failure_stage', {
  prepare: '准备配置', check: '配置校验', launch: '启动进程', cgroup: '进程分组',
  state: '保存状态', ready: '等待就绪', mode: '设置模式',
})
const reason = labels('properties.failure_reason', {
  prepare_failed: '配置生成失败', config_invalid: '配置无效', launch_failed: '进程启动失败',
  cgroup_failed: '进程分组失败', state_write: '状态写入失败', mode_sync_failed: '出站模式同步失败',
  core_exit: '内核提前退出', core_fatal: '内核致命错误', port_in_use: '端口占用',
  rule_set: '规则集初始化失败', permission_denied: '权限不足', api_auth: '接口认证失败',
  api_timeout: '接口超时', api_refused: '接口拒绝连接', api_version: '接口版本不兼容',
  api_unavailable: '接口不可用', no_instance: '无活动内核', other: '其他',
}, "'未上报'")
const trigger = labels('properties.trigger', {
  manual: '手动', boot: '开机', restart: '重启', config: '配置变更', recovery: '恢复',
})
const exit = labels('properties.exit_kind', { clean: '退出码 0', signal: '收到信号', error: '错误退出' })
row(3,
  insight('启动成功率', `SELECT ${rate} AS "成功率" ${starts}`, 'BoldNumber', {
    yAxis: [{ column: '成功率', settings: { formatting: { suffix: '%', decimalPlaces: 1 } } }],
  }),
  daily('每日启动次数', `SELECT ${day} AS day, countIf(${success}) AS "成功",
    countIf(properties.result = 'failure') AS "失败" ${starts}`, ['成功', '失败'], 'ActionsStackedBar'),
  insight('启动失败原因', `SELECT ${stage} AS "阶段", ${reason} AS "原因", count() AS "次数", uniqExact(distinct_id) AS "设备"
    ${starts} AND properties.result = 'failure' GROUP BY 1,2 ORDER BY 3 DESC`))
row(4, insight('各端启动表现 · 耗时仅计成功启动', `SELECT ${system} AS "平台",
    concat(properties.version, ' #', properties.build) AS "版本", ${trigger} AS "触发",
    concat(toString(${rate}), '%') AS "成功率", count() AS "启动", countIf(properties.result = 'failure') AS "失败",
    ${[50, 95].map(p => `round(quantileIf(0.${p})(toFloat(properties.duration_ms), ${success})) AS "P${p} (ms)"`).join(', ')}
    ${starts} GROUP BY 1,2,3 ORDER BY 5 DESC LIMIT 500`))
row(3, insight('意外退出 · 核心就绪后非计划停止', `SELECT ${system} AS "平台", properties.version AS "版本",
    ${exit} AS "退出类型", count() AS "次数", uniqExact(distinct_id) AS "影响设备",
    round(median(toFloat(properties.uptime_seconds))) AS "运行时长中位数 (秒)"
    ${filtered}event = 'core_unexpected_exit' GROUP BY 1,2,3 ORDER BY 4 DESC`))

section('功能使用 · V9')
row(3,
  insight('入站方式', `SELECT s.1 AS "平台", countIf(s.2 = 'tun') AS "TUN", countIf(s.2 = 'ebpf') AS "eBPF"
    FROM ${latest([system, 'properties.backend'], v9)} WHERE s.2 IN ('tun','ebpf') GROUP BY 1 ORDER BY 2 DESC`),
  insight('开机自启', `SELECT s.1 AS "平台", countIf(s.2 = 'true') AS "开启", countIf(s.2 = 'false') AS "关闭"
    FROM ${latest([system, 'toString(properties.auto_start)'], v9)} WHERE s.2 IN ('true','false') GROUP BY 1 ORDER BY 2 DESC`))
row(3,
  insight('应用代理', `SELECT os AS "平台", if(samples > 0, enabled, NULL) AS "开启",
    if(samples > 0, samples - enabled, NULL) AS "关闭",
    if(samples > 0, concat(toString(round(100.0 * enabled / samples, 1)), '%'), '未上报') AS "开启率"
    FROM (SELECT s.1 AS os, countIf(s.2 = 'true') AS enabled, countIf(s.2 IN ('true','false')) AS samples
      FROM ${latest([system, 'toString(properties.app_proxy)'], v9)} GROUP BY s.1)
    ORDER BY samples DESC, os`),
  insight('Android · eBPF 共享网络', `SELECT if(s.1 = 'true', '开启', '关闭') AS "状态", count() AS "设备", ${share} AS "占比"
    FROM ${latest(['toString(properties.shared_network)'], v9 + " AND properties.platform = 'android'")}
    WHERE s.1 IN ('true','false') GROUP BY s.1 ORDER BY s.1 DESC`))

section('系统分布')
const root = labels('properties.root_framework', { kernelsu: 'KernelSU', magisk: 'Magisk', apatch: 'APatch', multiple: '多框架' })
const vendor = labels('properties.manufacturer', {
  xiaomi: '小米', oneplus: '一加', oppo: 'OPPO', samsung: '三星', realme: '真我', vivo: 'vivo',
  google: 'Google', huawei: '华为', honor: '荣耀', other: '其他',
})
const mobileOS = labels('properties.android_api', {
  24: '7', 25: '7.1', 26: '8', 27: '8.1', 28: '9', 29: '10', 30: '11', 31: '12', 32: '12L',
  33: '13', 34: '14', 35: '15', 36: '16', 37: '17',
}, 'properties.os_version')
row(4, distribution('Android · 系统版本', `concat('Android ', ${mobileOS}, ' (API ', properties.android_api, ')')`, onAndroid),
  distribution('Android · Root 方案', root, onAndroid))
row(4, distribution('Android · 厂商', vendor, onAndroid), distribution('Android · 内核版本', 'properties.kernel_series', onAndroid))
row(4, distribution('Windows · 系统构建号', 'properties.os_build', v9 + " AND properties.platform = 'windows'"),
  insight('Linux · 发行版', `SELECT s.1 AS "发行版", s.2 AS "版本", s.3 AS "内核", count() AS "设备"
    FROM ${latest(['properties.distribution', 'properties.os_version', 'properties.kernel_series'], v9 + " AND properties.platform = 'linux'")}
    GROUP BY 1,2,3 ORDER BY 4 DESC`))

console.log(JSON.stringify({
  template: {
    template_name: 'NetProxy 设备统计',
    dashboard_description: '按运行后台的设备去重，首行按北京时间固定统计，其余默认近 30 天。分布取区间内最后一次活跃记录，离线上报可能延迟 7 天。',
    dashboard_filters: dateRange,
    tiles,
  },
}, null, 2))
