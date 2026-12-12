import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import { resolve } from 'node:path';

export default defineConfig({
  base: './',
  publicDir: false,
  plugins: [
    react(),
    {
      name: 'native-attachment-transport',
      enforce: 'pre',
      resolveId(id, importer) {
        if (id === '../lib/api' && importer?.endsWith('/features/LeadFiles.tsx'))
          return resolve('binary.ts');
      },
    },
  ],
  define: { __APP_VERSION__: JSON.stringify('2.16.0') },
  build: { target: 'chrome107', license: { fileName: 'third-party-licenses.txt' } },
  worker: { format: 'es' },
});
