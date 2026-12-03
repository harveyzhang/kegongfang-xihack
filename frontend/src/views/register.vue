<template>
  <KgfAuthShell>
    <el-form ref="registerRef" :model="registerForm" :rules="registerRules" class="kgf-auth-card kgf-glass kgf-glow-border" size="large" @submit.prevent>
      <div class="kgf-auth-card__head">
        <h2 class="kgf-auth-card__title">注册课工坊</h2>
        <p class="kgf-auth-card__sub">创建账号，加入你的租户工作区</p>
      </div>
      <el-form-item v-if="tenantEnabled" prop="tenantId">
        <el-select v-model="registerForm.tenantId" filterable placeholder="选择租户" style="width: 100%">
          <el-option v-for="item in tenantList" :key="item.tenantId" :label="item.companyName" :value="item.tenantId"> </el-option>
          <template #prefix><KgfIcon name="building" :size="18" class="kgf-auth-card__icon" /></template>
        </el-select>
      </el-form-item>
      <el-form-item prop="username">
        <el-input v-model="registerForm.username" type="text" auto-complete="off" placeholder="账号">
          <template #prefix><KgfIcon name="user" :size="18" class="kgf-auth-card__icon" /></template>
        </el-input>
      </el-form-item>
      <el-form-item prop="password">
        <el-input v-model="registerForm.password" type="password" show-password auto-complete="off" placeholder="密码" @keyup.enter="handleRegister">
          <template #prefix><KgfIcon name="lock" :size="18" class="kgf-auth-card__icon" /></template>
        </el-input>
      </el-form-item>
      <el-form-item prop="confirmPassword">
        <el-input
          v-model="registerForm.confirmPassword"
          type="password"
          show-password
          auto-complete="off"
          placeholder="确认密码"
          @keyup.enter="handleRegister"
        >
          <template #prefix><KgfIcon name="lock" :size="18" class="kgf-auth-card__icon" /></template>
        </el-input>
      </el-form-item>
      <el-form-item v-if="captchaEnabled" prop="code">
        <div class="kgf-auth-card__captcha">
          <el-input v-model="registerForm.code" auto-complete="off" placeholder="验证码" @keyup.enter="handleRegister">
            <template #prefix><KgfIcon name="key" :size="18" class="kgf-auth-card__icon" /></template>
          </el-input>
          <button type="button" class="kgf-auth-card__code" title="看不清？换一张" @click="getCode">
            <img :src="codeUrl" alt="验证码" />
          </button>
        </div>
      </el-form-item>
      <el-button :loading="loading" type="primary" class="kgf-btn-grad kgf-auth-card__submit" @click.prevent="handleRegister">
        {{ loading ? '注册中…' : '注册' }}
      </el-button>
      <div class="kgf-auth-card__row kgf-auth-card__row--end">
        <span class="kgf-auth-card__hint">已有账号？</span>
        <router-link class="kgf-auth-card__link" :to="'/login'">返回登录</router-link>
      </div>
    </el-form>
  </KgfAuthShell>
</template>

<script setup lang="ts">
import { getCodeImg, register, getTenantList } from '@/api/login';
import { RegisterForm, TenantVO } from '@/api/types';
import { to } from 'await-to-js';
import { useI18n } from 'vue-i18n';
import KgfAuthShell from '@/kgf/KgfAuthShell.vue';
import KgfIcon from '@/kgf/KgfIcon.vue';

const router = useRouter();

const { t } = useI18n();

const registerForm = ref<RegisterForm>({
  tenantId: '',
  username: '',
  password: '',
  confirmPassword: '',
  code: '',
  uuid: '',
  userType: 'sys_user'
});

// 租户开关
const tenantEnabled = ref(true);

const equalToPassword = (rule: any, value: string, callback: any) => {
  if (registerForm.value.password !== value) {
    callback(new Error(t('register.rule.confirmPassword.equalToPassword')));
  } else {
    callback();
  }
};

const registerRules: ElFormRules = {
  tenantId: [{ required: true, trigger: 'blur', message: t('register.rule.tenantId.required') }],
  username: [
    { required: true, trigger: 'blur', message: t('register.rule.username.required') },
    { min: 2, max: 20, message: t('register.rule.username.length', { min: 2, max: 20 }), trigger: 'blur' }
  ],
  password: [
    { required: true, trigger: 'blur', message: t('register.rule.password.required') },
    { min: 5, max: 20, message: t('register.rule.password.length', { min: 5, max: 20 }), trigger: 'blur' },
    { pattern: /^[^<>"'|\\]+$/, message: t('register.rule.password.pattern', { strings: '< > " \' \\ |' }), trigger: 'blur' }
  ],
  confirmPassword: [
    { required: true, trigger: 'blur', message: t('register.rule.confirmPassword.required') },
    { required: true, validator: equalToPassword, trigger: 'blur' }
  ],
  code: [{ required: true, trigger: 'change', message: t('register.rule.code.required') }]
};
const codeUrl = ref('');
const loading = ref(false);
const captchaEnabled = ref(true);
const registerRef = ref<ElFormInstance>();
// 租户列表
const tenantList = ref<TenantVO[]>([]);

const handleRegister = () => {
  registerRef.value?.validate(async (valid: boolean) => {
    if (valid) {
      loading.value = true;
      const [err] = await to(register(registerForm.value));
      if (!err) {
        const username = registerForm.value.username;
        await ElMessageBox.alert('<span style="color: red; ">' + t('register.registerSuccess', { username }) + '</font>', '系统提示', {
          dangerouslyUseHTMLString: true,
          type: 'success'
        });
        await router.push('/login');
      } else {
        loading.value = false;
        if (captchaEnabled.value) {
          getCode();
        }
      }
    }
  });
};

const getCode = async () => {
  const res = await getCodeImg();
  const { data } = res;
  captchaEnabled.value = data.captchaEnabled === undefined ? true : data.captchaEnabled;
  if (captchaEnabled.value) {
    codeUrl.value = 'data:image/gif;base64,' + data.img;
    registerForm.value.uuid = data.uuid;
  }
};

const initTenantList = async () => {
  const { data } = await getTenantList(false);
  tenantEnabled.value = data.tenantEnabled === undefined ? true : data.tenantEnabled;
  if (tenantEnabled.value) {
    tenantList.value = data.voList;
    if (tenantList.value != null && tenantList.value.length !== 0) {
      registerForm.value.tenantId = tenantList.value[0].tenantId;
    }
  }
};

onMounted(() => {
  getCode();
  initTenantList();
});
</script>

<style lang="scss" scoped>
.kgf-auth-card__row--end {
  justify-content: center;
  gap: 6px;
  margin: 18px 0 0;
}

.kgf-auth-card__hint {
  font-size: var(--kgf-fs-sm);
  color: var(--kgf-text-muted);
}
</style>
