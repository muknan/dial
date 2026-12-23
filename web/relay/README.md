# A relay for the web app

Browsers refuse some providers: a secure page can't use a plain `http://` address, and a server has to say that other sites may read its answers. The Windows and Android TV apps have neither limit. If the web app says it can't reach your provider, this small program passes the lists and the video through your own Cloudflare account.

## Set it up

You need a free [Cloudflare account](https://dash.cloudflare.com/sign-up) and Node.js. In this folder:

1. Sign in. A browser window opens and asks you to allow it.

   ```
   npx wrangler login
   ```

2. Put it online. The answer ends with its address, like `https://dial-relay.you.workers.dev`.

   ```
   npx wrangler deploy
   ```

3. Give it a key of at least 16 letters and numbers. Make one up and keep it to yourself: anyone who has it can send traffic through your account.

   ```
   npx wrangler secret put KEY
   ```

4. In Dial, choose **I have a relay** when signing in, or **Relay** in Settings, and enter the address with your key at the end:

   ```
   https://dial-relay.you.workers.dev/your-key
   ```

## Good to know

- Your sign-in and video pass through your own Cloudflare account. The relay stores nothing and writes no logs.
- The free plan allows 100,000 requests a day. Live TV as one long stream counts as a single request.
- Cloudflare workers can't open a provider address that is a bare number such as `203.0.113.7`. It has to be a name.
- Some providers block addresses that belong to data centres. Use the Windows or TV app if yours does.
- To remove it, run `npx wrangler delete`.
