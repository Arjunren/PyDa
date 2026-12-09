// Run with playwright-core, BROWSER_EXECUTABLE, and an optional SITE_URL.
const { chromium } = require("playwright-core");
const assert = require("node:assert/strict");
const { pathToFileURL } = require("node:url");
const path = require("node:path");
const fs = require("node:fs");
const site = process.env.SITE_URL || pathToFileURL(path.resolve("index.html")).href;
const latest = "https://github.com/Arjunren/PyDev/releases/latest";
const repo = "https://github.com/Arjunren/PyDev";
(async () => {
  const browser = await chromium.launch({executablePath:process.env.BROWSER_EXECUTABLE, headless:true});
  try {
    for (const [width,height] of [[1440,960],[768,1024],[360,800]]) {
      const page = await browser.newPage({viewport:{width,height}});
      const errors = [];
      page.on("pageerror", e => errors.push(String(e)));
      await page.goto(site);
      await page.locator(".site-splash").waitFor({state:"visible"});
      await page.locator(".site-splash").waitFor({state:"hidden",timeout:3500});
      await page.evaluate(() => document.fonts.ready);
      assert.equal(await page.title(),"PyDa — Python Development Anywhere");
      assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
      for (const el of await page.locator('.hero img').all()) assert(await el.evaluate(img=>img.complete && img.naturalWidth>0));
      if(process.env.SCREEN_DIR) {
        fs.mkdirSync(process.env.SCREEN_DIR,{recursive:true});
        await page.screenshot({path:path.join(process.env.SCREEN_DIR,"landing-"+width+".png")});
      }
      assert.equal(await page.evaluate(()=>getComputedStyle(document.documentElement).scrollBehavior),"smooth");
      assert.equal(await page.locator("#updates dt").count(),4);
      assert.match(await page.locator("#updates").innerText(),/Development preview/i);
      assert.equal(await page.getByText("Online",{exact:true}).count(),0);
      const updateQuestion=page.locator("details").filter({hasText:"How do updates work"});
      await updateQuestion.locator("summary").click();
      assert(await updateQuestion.locator("p").isVisible());
      for (const target of ["updates","features","preview","why"]) {
        if(width<=680) {
          await page.locator(".menu").click();
          assert.equal(await page.locator(".menu").getAttribute("aria-expanded"),"true");
        }
        await page.locator('nav a[href="#'+target+'"]').click();
        await page.waitForFunction(id => location.hash==="#"+id,target);
        if(width<=680) assert.equal(await page.locator(".menu").getAttribute("aria-expanded"),"false");
      }
      await page.locator('.actions a[href="#features"]').click();
      await page.waitForSelector(".card.shown");
      for (const [i,key] of ["editor","terminal","database"].entries()) {
        const control = page.locator('[data-view="'+i+'"]');
        await control.click();
        assert.equal(await control.getAttribute("aria-pressed"),"true");
        await page.waitForFunction(k=>{const im=document.querySelector("#view-image");return im.src.endsWith(k+".webp") && im.complete && im.naturalWidth>0;},key);
        assert((await page.locator("#full-image").getAttribute("href")).endsWith(key+".webp"));
      }
      const outgoing=await page.locator('a[href^="https://"]').evaluateAll(links=>
        links.map(link=>new URL(link.href)).filter(url=>url.origin!==location.origin).map(url=>url.href));
      assert(outgoing.every(h=>h===repo || h===latest));
      assert.equal(outgoing.filter(h=>h===latest).length,4);
      // Intercept only external navigation. The release URL is also checked over HTTPS during publication.
      await page.route("https://github.com/**",route=>route.fulfill({body:"Destination reached"}));
      for (const selector of [".nav-download",".actions .primary",".download .button","footer a[href$='/latest']","footer a[href$='/PyDev']"]) {
        await page.goto(site);
        if(selector===".nav-download" && width<=680) await page.locator(".menu").click();
        await page.locator(selector).click();
        assert.equal(page.url(),selector.endsWith("/PyDev']")?repo:latest);
      }
      await page.emulateMedia({reducedMotion:"reduce"});
      await page.goto(site);
      assert.equal(await page.locator(".site-splash").isVisible(),false);
      assert.equal(await page.evaluate(()=>getComputedStyle(document.documentElement).scrollBehavior),"auto");
      assert.equal(await page.locator(".waiting").count(),0);
      assert.deepEqual(errors,[]);
      console.log("Passed navigation, screenshots, reveal and reduced-motion checks at",width,height);
      await page.close();
    }
  } finally { await browser.close(); }
})().catch(e=>{console.error(e);process.exitCode=1;});
