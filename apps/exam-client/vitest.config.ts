import { defineConfig } from 'vitest/config';

export default defineConfig({
  test: {
    include: ['core/**/*.test.ts', 'probes/**/*.test.ts', 'main/**/*.test.ts'],
    environment: 'node',
    testTimeout: 15000
  }
});
