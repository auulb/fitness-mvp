import { defineConfig } from 'vitest/config';

export default defineConfig({
  test: {
    environment: 'node',
    include: ['test/**/*.test.ts'],
    testTimeout: 20_000,
    hookTimeout: 30_000,
    // 迁移测试操作同一测试库，串行执行避免并发迁移互相干扰
    fileParallelism: false,
  },
});
