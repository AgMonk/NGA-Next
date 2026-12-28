<script setup lang="ts">
/**
 * 用户中心（参考 ts-nga-local User.vue 布局无关、功能对齐）
 *
 * 数据：userinfo（ucp get uid）。显示基本信息/头像/BUFF/声望/签名；签名是 BBCode，
 * 用 `BbsCodeRender` 渲染（url/collapse/img/quote），不直接输出原文。`
 * 「关注 / 取关」已接（FollowApi），道具、私信（新会话弹窗）、编辑签名/头像已接；
 * 「拉黑」接**屏蔽用户**（`ucp set_block_word` 第三行，非私信黑名单）；「发言」入口
 * （主题 / 回复）放在基本信息「UID」之后，本人视角隐藏私信与拉黑；分享可复制
 * BBCode（`[uid=]`）与官方 ucp 地址。
 *
 * ⚠️ **路由参数 uid ≠ 生效账号**：`route.params.uid` 是「正在查看的用户」，
 * 而请求用的 Cookie 来自**生效账号**（本标签页绑定的账号，见
 * `stores/accounts.ts`）。故访问他人主页**不会**切换生效账号，
 * 「路由跳转不造成账号切换」在此成立。
 */
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fetchOldNames, fetchUserInfo, type OldName, type UserInfo } from '@/api/user'
import { fetchAvatarEditInfo } from '@/api/avatar'
import { followUser, unfollowUser } from '@/api/follow'
import { fetchBlockConfig, setBlockConfig } from '@/api/privacy'
import { compileRules, matchAuthor } from '@/utils/blockMatch'
import { fmtUnixTime } from '@/utils/format'
import { displaySrc, imageExhausted, reportImageError } from '@/utils/imageSource'
import BrokenImage from '@/components/BrokenImage.vue'
import BbsCodeRender from '@/components/BbsCodeRender.vue'
import ItemUseDialog from '@/components/ItemUseDialog.vue'
import SignatureEditDialog from '@/components/SignatureEditDialog.vue'
import AvatarEditDialog from '@/components/AvatarEditDialog.vue'
import NewMessageDialog from '@/components/NewMessageDialog.vue'
import { useAccountsStore } from '@/stores/accounts'
import { useBlockFilterStore } from '@/stores/blockFilter'
import { stripSubjectTags } from '@/utils/subjectTags'

const route = useRoute()
const router = useRouter()
const accounts = useAccountsStore()
/** 名单变更后同步过滤层（否则已打开的列表仍按旧规则折叠） */
const blockFilter = useBlockFilterStore()

/** 被查看的用户（路由参数）——与生效账号无关 */
const uid = computed(() => String(route.params.uid ?? ''))
const info = ref<UserInfo>()
const loading = ref(false)
const errorText = ref('')
/** 道具弹窗（对人）：目标就是当前被查看的 uid */
const itemUseVisible = ref(false)
/* 本人专属弹窗：编辑签名 / 编辑头像 / 发起私信 */
const signVisible = ref(false)
const avatarVisible = ref(false)
const messageVisible = ref(false)
/** 能否对该用户使用道具：需要有生效账号，且目标是实名用户（匿名 uid 为负） */
const canUseItem = computed(() => !!accounts.active && Number(uid.value) > 0)
/** 曾用名（仅在 `usernameChanged` 为真时拉取；`ucp` 有 503 频率限制，不为每位用户多打一次） */
const oldNames = ref<OldName[]>([])

/**
 * 货币展示：money 单位为铜币，按官方 commonui.calc_money 规则换算金币/银币/铜币。
 * 金币 = floor(铜/10000)，银币 = floor(铜/100) - 金×100，铜币 = 余数。
 */
function fmtMoney(parts: UserInfo['moneyParts']): string {
  const seg: string[] = []
  if (parts.gold) seg.push(`${parts.gold} 金币`)
  if (parts.silver) seg.push(`${parts.silver} 银币`)
  if (parts.copper) seg.push(`${parts.copper} 铜币`)
  if (!seg.length) return '0 铜币'
  return `${seg.join(' ')}（共 ${parts.raw} 铜币）`
}

async function load() {
  if (!accounts.active) {
    errorText.value = '请先在右上角导入账号 Cookie'
    return
  }
  loading.value = true
  errorText.value = ''
  oldNames.value = []
  try {
    info.value = await fetchUserInfo(uid.value)
    void loadOldNames()
    void loadBlockState()
  } catch (e) {
    errorText.value = `加载失败：${e instanceof Error ? e.message : String(e)}`
  } finally {
    loading.value = false
  }
}

/**
 * 曾用名：官方 `ucp get` 的 `usernameChanged` 非 0 才有内容（`ucp.js:160` 的「改名」入口
 * 同样按该标记显示），因此只在标记为真时请求 `ucp&__act=oldname`。
 * 失败（含 503 频率限制）静默降级为不展示，不影响用户中心主体。
 */
async function loadOldNames() {
  const d = info.value
  if (!d?.usernameChanged) return
  try {
    const list = await fetchOldNames(d.uid)
    // 期间又切了别的用户：丢弃过期结果
    if (String(info.value?.uid ?? '') === String(d.uid)) oldNames.value = list
  } catch {
    oldNames.value = []
  }
}

/* ---------------- 拉黑（= 屏蔽用户）/ 发言 ---------------- */

/**
 * 「拉黑」对应的是**屏蔽用户**，不是私信黑名单。
 *
 * `ucp get_block_word` / `set_block_word` 的配置是三行文本，第三行是空格分隔的
 * 屏蔽用户（用户名 / UID / UID与用户名，见 `api/privacy.ts`）；被屏蔽者的发言
 * 在列表/楼层里不再出现。私信黑名单是另一套（`message add_block`），
 * 入口在「设置 → 隐私」，两者不要混用。
 */
const blockBusy = ref(false)
/** 当前被查看者是否已在屏蔽名单里 */
const blocked = ref(false)

/**
 * 屏蔽名单里是否有该用户。
 *
 * 直接复用过滤层的 `compileRules` + `matchAuthor`，而不是自己比对字符串：
 * 名单里三种形态都有（`12345/某用户`、`某用户`、`12345`），且可能全角/大小写/零宽字符不同，
 * 自己比对会漏掉 `uid/用户名` 这种最常见形态，表现为「明明在名单里，按钮却显示『拉黑』」。
 */
function isBlockedIn(list: string, targetUid: number, username: string): boolean {
  if (!(targetUid > 0)) return false
  return matchAuthor(targetUid, username, compileRules('', list, true)).length > 0
}

/** 读一次屏蔽名单判断当前状态；失败静默（不打断用户中心主体，也避免 503 打扰） */
async function loadBlockState() {
  const d = info.value
  if (!d || isSelf.value || !accounts.active || d.uid <= 0) return
  try {
    const cfg = await fetchBlockConfig(accounts.activeUid)
    blocked.value = isBlockedIn(cfg.users, Number(d.uid), d.username)
  } catch {
    blocked.value = false
  }
}

/**
 * 切换屏蔽状态。
 *
 * 每次**先重读再整份写回**（`set_block_word` 是整份覆盖）：既不会用页面加载时的
 * 旧快照盖掉别处刚改的关键词行，也能认出「当初是按用户名加的」条目。
 * 写入统一用 **uid**（稳定，改名不会失效；文档明确允许该形态）。
 */
async function toggleBlock() {
  const d = info.value
  if (!d) return
  if (!accounts.active) {
    ElMessage.warning('请先在右上角导入账号 Cookie')
    return
  }
  if (blocked.value) {
    try {
      await ElMessageBox.confirm(`确定取消屏蔽「${d.username}」？其发言将重新可见。`, '取消屏蔽', {
        type: 'warning',
        confirmButtonText: '取消屏蔽',
      })
    } catch {
      return
    }
  }
  blockBusy.value = true
  try {
    const cfg = await fetchBlockConfig(accounts.activeUid)
    const entries = cfg.users.split(/\s+/).filter(Boolean)
    const rest = entries.filter((e) => !isBlockedIn(e, Number(d.uid), d.username))
    const next = blocked.value ? rest : [...rest, String(d.uid)]
    const msg = await setBlockConfig({ keywords: cfg.keywords, users: next.join(' ') })
    blocked.value = !blocked.value
    // 名单变了：丢弃过滤层缓存，列表/楼层按新规则重新判定（同设置页保存后的处理）
    blockFilter.invalidate()
    void blockFilter.ensure(accounts.activeUid)
    ElMessage.success(`${blocked.value ? '已屏蔽' : '已取消屏蔽'}「${d.username}」${msg ? `：${msg}` : ''}`)
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    blockBusy.value = false
  }
}

/** 分享用户主页：BBCode 用户链接 / 官方 ucp 地址 */
async function onShare(kind: 'bbscode' | 'url') {
  const d = info.value
  if (!d || !(Number(d.uid) > 0)) return
  const official = `https://bbs.nga.cn/nuke.php?func=ucp&uid=${d.uid}`
  const text = kind === 'bbscode' ? `[uid=${d.uid}]${stripSubjectTags(d.username)}[/uid]` : official
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success(kind === 'bbscode' ? '已复制 BBCode 链接' : '已复制官方链接')
  } catch {
    ElMessage.error('复制失败（浏览器剪贴板权限）')
  }
}

/** 「画像分析」= 以该用户为目标的用户画像分析页（uid 经 query 带入并预填） */
function gotoProfileAnalysis() {
  if (!(Number(uid.value) > 0)) return
  void router.push({ name: 'profile-analysis', query: { uid: uid.value } })
}

/** 签名保存后同步到页面（不重拉 ucp：该接口有 503 频率限制） */
function onSignSaved(sign: string) {
  if (info.value) info.value.sign = sign
}

/**
 * 头像保存后同步：走 `set_avatar get&edit=1`（轻量、无 ucp 频率限制），
 * 而不是重拉整个用户信息。
 */
async function onAvatarSaved() {
  try {
    const d = await fetchAvatarEditInfo(uid.value)
    if (info.value) info.value.avatars = d.avatars
  } catch {
    // 取不到就保持旧列表，用户可手动刷新
  }
}

/* ---------------- 关注 / 取关 ---------------- */

/** 是否正在看自己（看自己时没有关注按钮） */
const isSelf = computed(() => !!accounts.activeUid && String(accounts.activeUid) === uid.value)
const followBusy = ref(false)

/**
 * 关注 / 取消关注该用户（FollowApi `type=1` / `type=8`）。
 *
 * 当前状态取自 `ucp get` 的 `follow` 字段（1=已关注、0/缺失=未关注，`[实测]` 2026-12-10），
 * 写操作成功后只翻本地标志，不重拉整个用户信息（`ucp` 有 503 频率限制）。
 */
async function toggleFollow() {
  const d = info.value
  if (!d) return
  if (!accounts.active) {
    ElMessage.warning('请先在右上角导入账号 Cookie')
    return
  }
  if (d.followed) {
    try {
      await ElMessageBox.confirm(`确定取消关注「${d.username}」？`, '取消关注', {
        type: 'warning',
        confirmButtonText: '取消关注',
        confirmButtonClass: 'el-button--danger',
      })
    } catch {
      return
    }
  }
  followBusy.value = true
  try {
    const msg = d.followed ? await unfollowUser(d.uid) : await followUser(d.uid)
    ElMessage.success(msg)
    d.followed = !d.followed
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : String(e))
  } finally {
    followBusy.value = false
  }
}

function firstAvatar(avatarUrl?: string[] | string): string | undefined {
  if (!avatarUrl) return undefined
  const first = Array.isArray(avatarUrl) ? avatarUrl[0] : avatarUrl.split('|')[0]?.trim()
  return first || undefined
}

/** 取图地址（按「设置 - 行为 - 图片加载」选直连/站内）与失败回退，见 `utils/imageSource.ts` */
function imgSrc(source?: string): string | undefined {
  return displaySrc(source)
}
function imgErr(source?: string): void {
  reportImageError(source)
}
/** 两条取图路径都失败 → 「裂开的图片」占位 */
function imgBroken(source?: string): boolean {
  return imageExhausted(source)
}
/**
 * 主头像源地址：buff 改写结果（131 换脸）优先，111 隐藏时不展示。
 * 头像相册（`info.avatars`）保持原图，不受 buff 影响。
 */
const headAvatar = computed<string | undefined>(() => {
  const d = info.value
  if (!d || d.avatarHidden) return undefined
  return d.avatarDisplay ?? firstAvatar(d.avatars)
})
/** 头像缩略列表的预览地址（保持与缩略图同一方式） */
const avatarPreviewList = computed(() =>
  (info.value?.avatars ?? []).map((a) => displaySrc(a)).filter((u): u is string => !!u),
)

const descriptions = computed<Array<{ label: string; value: string; to?: string }>>(() => {
  const d = info.value
  if (!d) return []
  return [
    { label: '用户组', value: `${d.groupName} (${d.groupId})` },
    { label: '威望', value: d.rvrc ? String(d.rvrc / 10) : '' },
    { label: '注册时间', value: d.regdate ? fmtUnixTime(d.regdate) : '' },
    { label: '发帖数', value: String(d.posts) },
    { label: '总赞数', value: d.totalAgree !== undefined ? String(d.totalAgree) : '' },
    { label: '本年度获赠礼物', value: d.totalGifts !== undefined ? String(d.totalGifts) : '' },
    { label: '关注', value: String(d.followNum) },
    { label: '被关注', value: String(d.followByNum) },
    { label: '货币', value: d.moneyParts.raw > 0 ? fmtMoney(d.moneyParts) : '' },
    { label: '激活状态', value: d.accountStatus },
    { label: '个人版面', value: d.userForum?.name ?? '', to: d.userForum ? `/forum/${d.userForum.fid}` : undefined },
  ].filter((x) => x.value)
})

onMounted(load)

// 路由参数变化（/user/A → /user/B，同一组件复用）：重新加载被查看的用户
watch(uid, load)

// 生效账号变化：本标签页切换账号后，请求用的 Cookie 变了，需重拉
watch(
  () => accounts.activeUid,
  () => {
    void load()
  },
)
</script>

<template>
  <div v-loading="loading" class="user-center">
    <el-alert v-if="errorText" type="warning" :title="errorText" show-icon :closable="false" />

    <template v-else-if="info">
      <div class="head">
        <!-- 主头像按 buff 改写（131 变羊/变POI 换脸、111 隐藏）；头像相册仍展示原图。
             el-avatar 自身在 img 加载失败时只回退成插槽文案，故这里接管 error 走
             「直连 ↔ 站内代理」降级（imgErr），下次渲染即换另一条链路。 -->
        <el-avatar :size="56" :src="imgSrc(headAvatar)" shape="square" @error="imgErr(headAvatar)">
          {{ info.username.slice(0, 2) }}
        </el-avatar>
        <div class="head-main">
          <h2 class="username">{{ info.username }}</h2>
          <div class="head-sub">
            <span v-if="info.groupName">{{ info.groupName }}</span>
            <span v-if="info.ipLoc">IP 属地：{{ info.ipLoc }}</span>
          </div>
        </div>
      </div>

      <!-- 操作按钮组：道具、关注/取关、私信、拉黑（= 屏蔽其发言）、分享、画像分析；
           发言（主题/回复）移入下方「基本信息」，本人视角隐藏私信与拉黑 -->
      <div class="actions">
        <el-button size="small" :disabled="!canUseItem" @click="itemUseVisible = true">道具</el-button>
        <el-button
          v-if="!isSelf"
          size="small"
          :type="info.followed ? 'default' : 'primary'"
          :loading="followBusy"
          :title="info.followed ? '已关注，点击取消关注' : `关注 ${info.username}`"
          @click="toggleFollow"
        >
          {{ info.followed ? '已关注' : '关注' }}
        </el-button>
        <el-button v-if="!isSelf" size="small" :disabled="!accounts.active" @click="messageVisible = true">
          私信
        </el-button>
        <el-button
          v-if="!isSelf"
          size="small"
          type="danger"
          plain
          :disabled="!canUseItem"
          :loading="blockBusy"
          :title="blocked ? '已屏蔽其发言，点击取消' : '屏蔽该用户的发言（写入屏蔽名单）'"
          @click="toggleBlock"
        >
          {{ blocked ? '取消拉黑' : '拉黑' }}
        </el-button>
        <el-dropdown trigger="click" @command="onShare">
          <el-button size="small" :disabled="!(Number(uid) > 0)">分享</el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="bbscode">复制 BBCode 链接</el-dropdown-item>
              <el-dropdown-item command="url">复制官方链接</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <el-button size="small" :disabled="!(Number(uid) > 0)" @click="gotoProfileAnalysis">
          画像分析
        </el-button>
      </div>

      <h3>基本信息</h3>
      <el-descriptions :column="3" border size="small">
        <el-descriptions-item label="UID">{{ info.uid }}</el-descriptions-item>
        <el-descriptions-item label="发言">
          <router-link
            class="forum-link"
            :to="{ name: 'user-topics', params: { uid: String(uid) } }"
          >主题</router-link>
          <span class="speech-sep">/</span>
          <router-link
            class="forum-link"
            :to="{ name: 'user-replies', params: { uid: String(uid) } }"
          >回复</router-link>
        </el-descriptions-item>
        <el-descriptions-item v-for="d in descriptions" :key="d.label" :label="d.label">
          <router-link v-if="d.to" :to="d.to" class="forum-link">{{ d.value }}</router-link>
          <template v-else>{{ d.value }}</template>
        </el-descriptions-item>
      </el-descriptions>

      <!-- 曾用名：只对改过名的用户展示（ucp get 的 usernameChanged 标记） -->
      <template v-if="oldNames.length">
        <h3>曾用名（{{ oldNames.length }}）</h3>
        <div class="block">
          <div v-for="(n, i) in oldNames" :key="`${i}-${n.username}`" class="line">
            {{ n.username }}
            <span v-if="n.time" class="muted">（至 {{ fmtUnixTime(n.time) }}）</span>
          </div>
        </div>
      </template>

      <template v-if="info.medals.length">
        <h3>勋章（{{ info.medals.length }}）</h3>
        <ul class="block list medal-list">
          <li v-for="m in info.medals" :key="m.subTypeId">
            <BrokenImage v-if="imgBroken(m.url)" class="medal-icon" :title="`${m.name}加载失败`" />
            <img v-else :src="imgSrc(m.url)" :alt="m.name" class="medal-icon" loading="lazy" @error="imgErr(m.url)" />
            <b>{{ m.name }}</b>
            <span v-if="m.description" class="muted">：{{ m.description }}</span>
          </li>
        </ul>
      </template>

      <template v-if="info.title || info.honor || info.sign || isSelf">
        <h3>
          头衔 / 签名
          <el-button v-if="isSelf" size="small" text type="primary" @click="signVisible = true">
            编辑签名
          </el-button>
        </h3>
        <div class="block">
          <div v-if="info.title" class="line">头衔：{{ info.title }}</div>
          <div v-if="info.honor" class="line">荣誉：{{ info.honor }}</div>
          <div v-if="info.sign" class="line sign-line">
            <span class="sign-label">签名：</span>
            <div class="sign-body">
              <BbsCodeRender :bbcode="info.sign" />
            </div>
          </div>
          <div v-else-if="isSelf" class="line muted">签名：（未设置）</div>
        </div>
      </template>

      <template v-if="info.avatars.length > 1 || isSelf">
        <h3>
          头像（{{ info.avatars.length }}）
          <el-button v-if="isSelf" size="small" text type="primary" @click="avatarVisible = true">
            编辑头像
          </el-button>
        </h3>
        <div class="block avatars">
          <template v-for="(a, i) in info.avatars" :key="`${i}-${imgSrc(a)}`">
            <BrokenImage v-if="imgBroken(a)" class="avatar-img" title="头像加载失败" />
            <el-image
              v-else
              :src="imgSrc(a)"
              :initial-index="i"
              :preview-src-list="avatarPreviewList"
              fit="cover"
              class="avatar-img"
              loading="lazy"
              @error="imgErr(a)"
            />
          </template>
          <span v-if="isSelf && !info.avatars.length" class="muted">（未设置头像）</span>
        </div>
      </template>

      <template v-if="info.buffs.length">
        <h3>BUFF（{{ info.buffs.length }}）</h3>
        <ul class="block list">
          <li v-for="b in info.buffs" :key="b.id">
            {{ b.description }}
            <span v-if="b.start && b.end" class="muted">
              （{{ fmtUnixTime(b.start) }} — {{ fmtUnixTime(b.end) }}）
            </span>
          </li>
        </ul>
      </template>

      <template v-if="info.reputations.length">
        <h3>声望（{{ info.reputations.length }}）</h3>
        <ul class="block list">
          <li v-for="r in info.reputations" :key="r.name">
            <b>{{ r.name }}</b>
            <span class="muted">：{{ r.value }}{{ r.description ? `（${r.description}）` : '' }}</span>
          </li>
        </ul>
      </template>
    </template>

    <!-- 道具：对当前被查看的用户使用（从自己的仓库里挑「对人」道具） -->
    <ItemUseDialog
      v-if="info"
      v-model="itemUseVisible"
      mode="user"
      :uid="uid"
      :uname="info.username"
    />

    <!-- 编辑签名（本人） -->
    <SignatureEditDialog
      v-if="isSelf"
      v-model="signVisible"
      :uid="uid"
      @saved="onSignSaved"
    />
    <!-- 编辑头像（本人）：上传 / 设置 / 删除 -->
    <AvatarEditDialog v-if="isSelf" v-model="avatarVisible" :uid="uid" @saved="onAvatarSaved" />
    <!-- 发起私信 -->
    <NewMessageDialog
      v-if="info"
      v-model="messageVisible"
      :to="uid"
      :to-name="info.username"
    />
  </div>
</template>

<style scoped>
.user-center {
  min-height: 200px;
}
.head {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 14px;
}
.username {
  margin: 0 0 4px;
  font-size: 20px;
  color: var(--nga-txt0);
}
.head-sub {
  display: flex;
  gap: 12px;
  font-size: 12px;
  color: var(--nga-txt2);
}
.actions {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}
h3 {
  font-size: 14px;
  color: var(--nga-color-primary);
  border-left: 3px solid var(--nga-color-primary);
  padding-left: 8px;
  margin: 18px 0 10px;
}
.block {
  background: var(--nga-bg1);
  border: 1px solid var(--nga-border1);
  border-radius: 6px;
  padding: 12px;
}
.block.line,
.line {
  font-size: 13px;
  color: var(--nga-txt1);
  line-height: 1.8;
}
/* 签名是 BBCode（url/collapse/img/quote），按楼层同款渲染器输出，不能直接输出原文 */
.sign-line {
  display: flex;
  align-items: flex-start;
  gap: 4px;
}
.sign-label {
  flex-shrink: 0;
}
.sign-body {
  min-width: 0;
  flex: 1;
  word-break: break-word;
}
.list {
  margin: 0;
  padding-left: 20px;
  font-size: 13px;
  color: var(--nga-txt0);
  line-height: 1.9;
}
.muted {
  color: var(--nga-txt2);
  font-size: 12px;
}
.medal-list li {
  display: flex;
  align-items: center;
  gap: 8px;
}
.medal-icon {
  width: 24px;
  height: 24px;
  border-radius: 3px;
  flex-shrink: 0;
}
.forum-link {
  color: var(--el-color-primary);
  text-decoration: none;
}
.forum-link:hover {
  text-decoration: underline;
}
/* 基本信息「发言」：主题 / 回复 */
.speech-sep {
  margin: 0 6px;
  color: var(--nga-txt2);
}
.avatars {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}
.avatar-img {
  width: 80px;
  height: 80px;
  border-radius: 6px;
  cursor: pointer;
}
</style>
