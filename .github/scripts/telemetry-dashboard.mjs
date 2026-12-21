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
  row(2, { type: 'TEXT', transparent_background: true, body: '## ' + body })
}
function insight(name, query, display = 'ActionsTable', chartSettings) {
  return {
    type: 'INSIGHT', name,
    query: { kind: 'DataVisualizationNode', display, chartSettings, source: { kind: 'HogQLQuery', query } },
  }
}

const active = "event IN ('device_active', 'module_active')"
const platform = "if(event = 'module_active', 'android', properties.platform)"
const version = "coalesce(properties.version, properties.module_version)"
const day = "toDate(timestamp, 'Asia/Shanghai')"
const today = "toDate(now(), 'Asia/Shanghai')"
const filter = 'FROM events WHERE {filters} AND '
const colors = { Android: '#169765', Windows: '#2675DB', Linux: '#D97706', '异常退出': '#DE414D' }
function trend(name, query, series) {
  return insight(name, query, 'ActionsLineGraph', {
    xAxis: { column: 'day' },
    yAxis: series.map(column => ({ column, settings: { display: { color: colors[column] } } })),
    showLegend: true,
  })
}
function devices(name, days) {
  const period = days ? ` AND ${day} BETWEEN ${today} - ${days - 1} AND ${today}` : ''
  return insight(name, `SELECT uniqExact(distinct_id) FROM events WHERE ${active}${period}`, 'BoldNumber')
}

section('活跃设备 · 以下四项按北京时间固定窗口统计')
row(4, devices('今日活跃', 1), devices('近 7 天活跃', 7), devices('近 30 天活跃', 30), devices('累计观测设备', 0))
const systems = ['Android', 'Windows', 'Linux']
row(7,
  trend('各平台日活跃设备', `SELECT ${day} AS day, ${systems.map(os =>
    `nullIf(uniqExactIf(distinct_id, ${platform} = '${os.toLowerCase()}'), 0) AS ${os}`).join(', ')}
    ${filter}${active} GROUP BY day ORDER BY day`, systems),
  insight('版本覆盖 · 同一设备升级后可计入多版', `SELECT ${version} AS "版本", ${platform} AS "平台",
    uniqExact(distinct_id) AS "设备" ${filter}${active} GROUP BY 1, 2 ORDER BY 3 DESC LIMIT 20`))
row(6,
  insight('新增设备 · 首次活跃日在所选区间', `SELECT ${day} AS day, uniqExact(distinct_id) AS "新增"
    ${filter}${active} AND (distinct_id, ${day}) IN
    (SELECT distinct_id, min(${day}) FROM events WHERE ${active} GROUP BY distinct_id)
    GROUP BY day ORDER BY day`, 'ActionsBar', { xAxis: {column: 'day'}, yAxis: [{column: '新增'}] }),
  insight('分发渠道与内核', `SELECT properties.channel AS "渠道", properties.core_version AS "内核",
    properties.arch AS "架构", uniqExact(distinct_id) AS "设备" ${filter}event='device_active'
    GROUP BY 1, 2, 3 ORDER BY 4 DESC LIMIT 20`))

section('系统兼容性')
function breakdown(name, fields, where = active) {
  const columns = Object.entries(fields).map(([key, label]) => `properties.${key} AS "${label}"`)
  return insight(name, `SELECT ${columns.join(', ')}, uniqExact(distinct_id) AS "设备" ${filter}${where}
    AND properties.${Object.keys(fields)[0]} IS NOT NULL GROUP BY ${columns.map((_, i) => i + 1).join(', ')}
    ORDER BY ${columns.length + 1} DESC LIMIT 30`)
}
row(6, breakdown('Android · 系统与 Root', { android_api: 'API', root_framework: 'Root', kernel_series: '内核' }),
  breakdown('Android · 厂商', { manufacturer: '厂商' }))
row(6, breakdown('Windows · 系统构建', { os_build: '构建号' }),
  breakdown('Linux · 发行版与内核', {distribution: '发行版', os_version: '版本', kernel_series: '内核'}))

section('核心稳定性 · 启动耗时只计算成功样本')
const start = "event='core_start'"
const success = "properties.result='success'"
row(7, insight('版本对比 · 启动成功率与耗时', `SELECT properties.version AS "版本", properties.build AS "构建", properties.platform AS "平台",
  properties.trigger AS "触发", count() AS "尝试", round(100 * countIf(${success}) / count(), 2) AS "成功率 %",
  ${[50,95].map(p => `if(countIf(${success})>0, round(quantileIf(0.${p})(toFloat(properties.duration_ms), ${success})), NULL) AS "P${p} ms"`).join(', ')}
  ${filter}${start} GROUP BY 1,2,3,4 ORDER BY 5 DESC LIMIT 50`))
row(6, insight('启动失败阶段', `SELECT properties.failure_stage AS "阶段", count() AS "失败次数",
    uniqExact(distinct_id) AS "影响设备" ${filter}${start} AND properties.result='failure' GROUP BY 1 ORDER BY 2 DESC`),
  trend('就绪后异常退出 · 次数', `SELECT ${day} AS day, count() AS "异常退出"
    ${filter}event='core_unexpected_exit' GROUP BY day ORDER BY day`, ['异常退出']))
row(6, insight('异常退出 · 影响范围与运行时长', `SELECT properties.version AS "版本", properties.platform AS "平台",
  properties.exit_kind AS "退出类型", count() AS "次数", uniqExact(distinct_id) AS "影响设备",
  round(median(toFloat(properties.uptime_seconds))) AS "中位时长 秒"
  ${filter}event='core_unexpected_exit' GROUP BY 1,2,3 ORDER BY 4 DESC LIMIT 30`))

section('功能使用 · 按设备最近一次有效快照统计')
function feature(name, key) {
  return insight(name, `SELECT system AS "平台", value AS "设置", count() AS "设备" FROM
    (SELECT properties.platform AS system, distinct_id, argMax(properties.${key}, timestamp) AS value
    ${filter}event='device_active' AND properties.${key} IS NOT NULL GROUP BY system, distinct_id)
    GROUP BY system, value ORDER BY system, value`)
}
row(5, feature('入站后端', 'backend'), feature('核心开机自启', 'auto_start'))
row(5, feature('Android · 应用代理', 'app_proxy'), feature('Android · eBPF 共享网络', 'shared_network'))

console.log(JSON.stringify({
  template: {
    template_name: 'NetProxy · 设备与核心',
    dashboard_description: '固定窗口不随筛选变化。其余图表默认近 30 天，可按 platform、version 过滤；旧版只计入活跃与已有兼容性维度。',
    dashboard_filters: { date_from: '-30d' },
    tiles,
  },
}, null, 2))
