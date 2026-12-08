import type { CapacitorConfig } from '@capacitor/cli'

const config: CapacitorConfig = {
  appId: 'com.cortana.nungil',
  appName: '눈길',
  webDir: 'dist',
  android: {
    // 개발 중 로그 확인용. 배포 빌드에서는 false로.
    webContentsDebuggingEnabled: true,
  },
}

export default config
