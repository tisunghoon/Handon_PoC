import {defineConfig} from '@playwright/test'
export default defineConfig({
  testDir:'./tests',
  use:{baseURL:'http://localhost:5173',headless:true},
  webServer:[
    {command:'java -jar ../server/build/libs/handon.jar',url:'http://localhost:18086/health',
     env:{HANDON_TOKEN_A:'local-browser-a',HANDON_TOKEN_B:'local-browser-b',PORT:'18086'}},
    {command:'npm run dev -- --host localhost --port 5173 --strictPort',url:'http://localhost:5173'}
  ]
})
