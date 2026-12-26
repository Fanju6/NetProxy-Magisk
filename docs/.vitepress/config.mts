import { apiReference } from '../scripts/api-reference.mjs'
import { defineConfig } from 'vitepress'

const siteUrl = 'https://www.netproxy.store'

export default defineConfig({
  title: 'NetProxy',
  description: '基于 sing-box 的跨平台透明代理，支持 Android、Windows、Linux 和 Web 管理面板。',
  lang: 'zh-CN',
  base: '/',
  markdown: { config: apiReference },
  cleanUrls: true,
  lastUpdated: true,
  sitemap: {
    hostname: siteUrl
  },

  head: [
    ['link', { rel: 'icon', href: '/N.svg' }],
    ['meta', { name: 'theme-color', content: '#008a73' }],
    ['meta', { property: 'og:type', content: 'website' }],
    ['meta', { property: 'og:site_name', content: 'NetProxy' }],
    ['meta', { property: 'og:image', content: `${siteUrl}/Screenshot.jpg` }],
    ['meta', { name: 'twitter:card', content: 'summary_large_image' }],
    [
      'script',
      {
        async: '',
        src: 'https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js?client=ca-pub-4560980501971534',
        crossorigin: 'anonymous'
      }
    ]
  ],

  transformPageData(pageData, { siteConfig }) {
    const path = pageData.relativePath.replace(/(^|\/)index\.md$/, '/').replace(/\.md$/, '')
    const url = new URL(path, `${siteUrl}/`).href
    pageData.frontmatter.head = [
      ...(pageData.frontmatter.head ?? []),
      ['link', { rel: 'canonical', href: url }],
      ['meta', { property: 'og:url', content: url }],
      ['meta', { property: 'og:title', content: pageData.title || siteConfig.site.title }],
      ['meta', { property: 'og:description', content: pageData.description || siteConfig.site.description }]
    ]
  },

  themeConfig: {
    logo: '/N.svg',
    siteTitle: 'NetProxy',

    nav: [
      { text: '开始使用', link: '/guide/introduction' },
      { text: '配置参考', link: '/config/module' },
      { text: '开发者 API', link: '/api/' },
      { text: '管理面板', link: '/panel/', target: '_self' },
      { text: '更新日志', link: '/changelog' },
      {
        text: '更多',
        items: [
          {
            text: '项目',
            items: [
              { text: '设备统计', link: '/statistics' },
              { text: '运行原理', link: '/guide/philosophy' }
            ]
          },
          {
            text: '奶屁伙伴',
            items: [
              { text: '伙伴介绍', link: '/mascot/' },
              { text: '表情包', link: '/mascot/stickers' },
              { text: '股东名册', link: '/mascot/supporters' }
            ]
          },
          {
            text: '互动工具',
            items: [
              { text: '莫奈调色器', link: '/tools/monet' },
              { text: '祈愿模拟器', link: '/tools/gacha' }
            ]
          }
        ]
      }
    ],

    sidebar: {
      '/api/': [{
        text: 'NetProxy API',
        items: [
          { text: '快速开始', link: '/api/' },
          { text: '接口参考', link: '/api/reference' },
          { text: '数据模型', link: '/api/models' },
          { text: '实时事件', link: '/api/events' },
          { text: '连接与流量统计', link: '/api/activity' },
          { text: '错误码与恢复', link: '/api/errors' },
          { text: '连接与安全', link: '/config/http-api' },
          { text: 'OpenAPI 3.1', link: '/openapi.json' }
        ]
      }],
      '/mascot/': [
        {
          text: '奶屁伙伴',
          items: [
            { text: '两位伙伴与工坊故事', link: '/mascot/' },
            { text: '奶屁龙', link: '/mascot/dragon' },
            { text: '奶屁娘', link: '/mascot/niang' },
            { text: '表情包', link: '/mascot/stickers' },
            { text: '股东名册', link: '/mascot/supporters' },
            { text: '创作规范', link: '/mascot/production' }
          ]
        }
      ],
      '/guide/': [
        {
          text: '开始使用',
          items: [
            { text: '平台与功能', link: '/guide/introduction' },
            { text: '下载与安装', link: '/guide/installation' },
            { text: '第一次连接', link: '/guide/quick-start' }
          ]
        },
        {
          text: '日常使用',
          items: [
            { text: '管理器与 Web 面板', link: '/guide/manager' },
            { text: '节点、订阅与测速', link: '/guide/nodes-subscriptions' },
            { text: '应用代理与网络共享', link: '/guide/transparent-proxy' },
            { text: 'Wi-Fi 自动切换', link: '/guide/wifi-policy' },
            { text: 'Tailscale 组网', link: '/guide/tailscale' },
            { text: '请求与流量统计', link: '/guide/activity' }
          ]
        },
        {
          text: '维护与排障',
          items: [
            { text: '更新、备份与重置', link: '/guide/maintenance' },
            { text: 'Android 模块与磁贴', link: '/guide/android-manager' },
            { text: '故障排查', link: '/guide/faq' },
            { text: '运行原理', link: '/guide/philosophy' }
          ]
        }
      ],
      '/config/': [
        {
          text: '配置参考',
          items: [
            { text: '全局设置 netproxy.json', link: '/config/module' },
            { text: '入站配置', link: '/config/inbound' },
            { text: 'TUN 原生参数', link: '/config/tun' },
            { text: 'eBPF 原生参数', link: '/config/ebpf' },
            { text: 'sing-box 配置与运行时', link: '/config/singbox' },
            { text: '路由与 DNS', link: '/config/routing' },
            { text: '策略组', link: '/config/policy-groups' },
            { text: '管理地址与密钥', link: '/config/http-api' },
          ]
        }
      ],
      '/tools/': [
        {
          text: '互动工具',
          items: [
            { text: '莫奈调色器', link: '/tools/monet' },
            { text: '祈愿模拟器', link: '/tools/gacha' }
          ]
        }
      ]
    },

    socialLinks: [{ icon: 'github', link: 'https://github.com/NetProxy-Project/NetProxy' }],
    editLink: {
      pattern: 'https://github.com/NetProxy-Project/NetProxy/edit/main/docs/:path',
      text: '在 GitHub 上编辑此页'
    },
    footer: {
      message: '基于 GPL-3.0 许可证发布 · <a href="/privacy">隐私政策</a>',
      copyright: 'Copyright © 2024-present Fanju'
    },
    search: {
      provider: 'local',
      options: {
        translations: {
          button: { buttonText: '搜索文档', buttonAriaLabel: '搜索文档' },
          modal: {
            displayDetails: '显示详细内容',
            resetButtonTitle: '清空搜索',
            backButtonTitle: '返回',
            noResultsText: '没有找到相关内容',
            footer: { selectText: '打开', navigateText: '选择', closeText: '关闭' }
          }
        }
      }
    },
    outline: { label: '本页内容', level: [2, 3] },
    docFooter: { prev: '上一页', next: '下一页' },
    lastUpdated: { text: '最后更新' },
    returnToTopLabel: '返回顶部',
    sidebarMenuLabel: '菜单',
    darkModeSwitchLabel: '主题',
    lightModeSwitchTitle: '切换到浅色模式',
    darkModeSwitchTitle: '切换到深色模式'
  }
})
