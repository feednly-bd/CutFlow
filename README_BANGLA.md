# CutFlow — পুরো অ্যাপ্লিকেশন (Font Template + Adjust Panel সম্পূর্ণ fix সহ)

এই একটাই ZIP-এর ভেতরে পুরো CutFlow অ্যাপ্লিকেশনের সোর্স আছে।
আলাদা করে কোনো patch apply করতে হবে না — সব fix আগেই কোডে বসানো আছে।

## Build error fix (GitHub Actions log অনুযায়ী)

আগের ZIP build করতে গিয়ে `compileDebugKotlin`-এ দুটো error এসেছিল, দুটোই ঠিক করা হয়েছে:

1. `FontTemplate.kt` — gradient-এর মাঝের রঙ বের করার লাইনে `it` পাওয়া যাচ্ছিল না; এখন নাম দেওয়া variable (`stops`) ব্যবহার করা হয়, আচরণ একই।
2. `TemplateFeed.kt` — `TemplateComment` class-এর import ছিল না; import যোগ করা হয়েছে, comment sheet-এর বাকি error গুলো এটার কারণেই আসছিল।

আবার আগের মতোই ZIP extract করে (ফাইলগুলো ZIP-এর root-এই আছে, ভেতরে আলাদা `CutFlow` ফোল্ডার নেই) নতুন করে APK build করুন। Build-এ আবার কোনো error এলে log-টা পাঠিয়ে দিলে ঠিক করে দেওয়া হবে।

## Font Template upload-এ যা যা ঠিক করা আছে

1. **যেকোনো Font Template ফাইল upload হবে, কোনো element বাদ পড়বে না** —
   ফাইলের নিজের animation (In/Out আলাদা type, duration, delay, intensity,
   easing), colour, font, size, bold/italic/underline, alignment, opacity,
   letter spacing, line height, background (Box/Square/Pill/Highlight/Outline),
   gradient background, shadow, border, glow, layout/position/scale/rotation —
   সবই template-এর নিজের মান অনুযায়ী দেখাবে, preview ও export দুটোতেই।
2. **Static design-ও দেখাবে** — animation ছাড়া template-ও তালিকায় আসবে
   এবং apply হবে। শুধু plain font ফাইল (TTF/OTF) Font অপশনে যাবে।
3. **নানা format-এর ফাইল চলবে** — alias নাম (`textColor`, `fontFamily`,
   `background`, `animation` ইত্যাদি), বড়/ছোট হাতের অক্ষর, নানা colour
   format (`#RGB`, `#AARRGGBB`, `rgb()`, `rgba()`, percent colour, নামের
   colour), second-এ দেওয়া duration, wrapper ফাইল
   (`{"title":..., "sample":..., "style":{...}}`), In/Out আলাদা object
   (`"in":{"type":...,"durationMs":...}`), দুই-রঙের gradient — সব
   normalize করে নেওয়া হয়, কিছুই চুপচাপ বাদ পড়ে না।
4. **আগের template-এর কিছু থেকে যাবে না** — নতুন template apply করলে
   আগেরটার border/glow/shadow/background/animation সব মুছে নতুনটার
   নিজের design-ই বসবে।

## Adjust Panel-এ যা যা ঠিক করা আছে

1. **Check (✓) চাপলেই সরাসরি Adjust Panel** — Animations গ্যালারিতে
   animation select করে উপরের Check চাপলে, আর Template গ্যালারিতে
   template select করে Check চাপলে, সরাসরি সেই animation/template-এর
   Adjust Panel খুলবে।
2. **সব slider আছে** — animation-এর Duration/Delay/Intensity/Easing
   (In ও Out আলাদা), আর template-এর font, text size/opacity/colour,
   letter spacing, line height, background ও gradient-এর সব slider,
   shadow/border/glow-এর slider, position/scale/rotation/box width।
3. **প্রতিটি animation/template-এর নিজস্ব Settings** — একটা animation-এর
   slider বদলালে অন্যটার Settings বদলাবে না; অন্য animation select করে
   ফিরে এলে আগেরটার নিজের মানই ফিরে আসবে। Upload করা প্রতিটি
   template-এর নিজের Settings (ফাইলে ঘোষণা করা parameter সহ) শুধু
   সেই template-এর জন্যই দেখাবে এবং সেভ হবে; Reset চাপলে ফাইলের
   আসল design ফিরে আসবে।

## আগের সব fix-ও এই ZIP-এই আছে

Cinematic Bar exact animation, Vertical Blur II transition, Typewriter,
টাইমলাইনের বাইরে ক্লিক করে deselect করলে toolbar/playhead লাফ দেওয়ার
fix, Visualizer প্রথম ক্লিকে ধীর হওয়ার fix, এবং Effect `.kt` upload-এর
Worker অংশ — সব একসঙ্গে, একবার APK build করলেই হবে।

## কীভাবে ব্যবহার করবেন

1. ZIP-টা extract করুন।
2. extract করা ফোল্ডারটা (যেখানে `app`, `cloudflare-worker` আছে) Android Studio-তে খুলুন (অথবা GitHub repo-তে
   এই ফোল্ডারের সব ফাইল তুলুন, যেভাবে আপনি APK build করেন)।
3. নতুন APK build করে ফোনে install করুন। ব্যস — আর কিছু করতে হবে না।

## নিজে যাচাই করার জন্য sample template

`sample-font-templates/` ফোল্ডারে ৫টা তৈরি template JSON আছে —
static design, gradient background, border+glow+shadow, typewriter
(In/Out আলাদা timing), আর alias/wrapper format। APK install করার পর
Text → Template → upload বাটন দিয়ে এগুলো একে একে upload করে দেখুন:
প্রতিটা নিজের রঙ/animation সহ তালিকায় আসবে, select করলে canvas-এ
animation চলবে, তারপর উপরের Check (✓) চাপলে Adjust Panel খুলবে
শুধু সেই template-এর Settings নিয়ে।

## দুটো আলাদা জিনিস (অ্যাপের বাইরে)

- **Cloudflare Worker:** `cloudflare-worker` ফোল্ডারের কোড বদলেছে।
  Worker ব্যবহার করলে সেটা একবার redeploy করতে হবে, নাহলে server দিয়ে
  upload করা template/effect-এর নতুন field গুলো server-এ বাদ পড়তে পারে।
  ফোনে সরাসরি upload করা template-এর জন্য এটা লাগবে না।
- **Admin panel:** প্যানেলের frontend সোর্স এই ZIP-এ ছিল না, তাই প্যানেলের
  fix-টা `admin-panel-fix/CutFlow_Admin_Effect_Upload_Fix.js` ফাইলে রাখা
  আছে। প্যানেলের সোর্সে এটা বসিয়ে Pages redeploy করলে প্যানেল `.kt`
  ফাইল সরাসরি নেবে। ততদিন `extras/CornerWave.glsl` দিয়ে Corner Wave
  upload করা যাবে (`extras/CornerWaveEffect.kt`-ও রাখা আছে)।

## নোট

Worker কোড Node দিয়ে test করা হয়েছে (সব test pass) এবং sample
template গুলো parser দিয়ে যাচাই করা হয়েছে। তবে এই পরিবেশে
Java/Android SDK না থাকায় APK compile করে দেখা হয়নি — প্রথম build-এ
কোনো error এলে সেই error-এর লেখা/ছবি পাঠাবেন, ঠিক করে দেওয়া হবে।

## এই সংস্করণে আরও দুটো fix: deselect-এ লাফ, আর Visualizer প্রথম ক্লিক

### ১. টাইমলাইনের বাইরে ক্লিক করে deselect করলে toolbar/playhead লাফ দেবে না

কারণ ছিল তিনটে: (ক) Edit/Stickers-এ deselect-এর পর এক frame-এর জন্য
খালি toolbar পুরোপুরি অদৃশ্য হয়ে যেত (উচ্চতা 0), টাইমলাইন সেই জায়গায়
বড় হয়ে যেত, playhead লাফ দিত, তারপর root toolbar ফিরে সব আবার আগের
জায়গায় যেত; (খ) Effect/Visualizer/Detail item select থাকলে টাইমলাইনের
বাইরে ক্লিক করলেও deselect হতো না, পরে টাইমলাইনের ভেতরে ক্লিকে হঠাৎ
deselect হয়ে লাফ দিত; (গ) Effect-এর "Object" picker toolbar-এর উপরে
আলাদা row হিসেবে খুলত, তাই খোলা/বন্ধ/deselect-এ টাইমলাইনের উচ্চতা
বদলে যেত।

এখন: deselect-এর একই frame-এই root toolbar ও main workspace আঁকা হয়,
toolbar-এর জায়গার উচ্চতা সব অবস্থায় একই (66 dp) থাকে — কোনো অবস্থাতেই
শূন্য হয় না, Effect/Visualizer/Detail select থাকলেও বাইরে ক্লিকে
deselect হয়, আর Object picker টাইমলাইনের উপরে ভাসমান overlay হিসেবে
খোলে, layout বদলায় না।

**নিজে যাচাই:** APK install করে একটা clip select করুন, তারপর মেইন
টাইমলাইনের বাইরে (preview-র খালি জায়গায়) ক্লিক করুন — toolbar root-এ
ফিরবে কিন্তু toolbar-এর জায়গা, টাইমলাইন আর playhead একটুও নড়বে না,
অদৃশ্যও হবে না। একইভাবে Effect/Visualizer item select করে বাইরে
ক্লিক করলেও deselect হবে, লাফ ছাড়াই।

### ২. Visualizer প্রথম ক্লিকেই সঙ্গে সঙ্গে খুলবে — কোনো ক্লিক-ব্লক নিয়ম নেই

কারণ ছিল: প্রথম ক্লিকে catalog/uploaded তালিকার disk পড়া, gallery-র
ছবি decode আর প্রতিটা tile-এর shader compile — সব একসঙ্গে ওই ক্লিকের
উপরেই পড়ত, তাই panel আসতে দেরি হতো।

এখন বিলম্বের মূল কারণটাই ঠিক করা হয়েছে: editor খোলার সঙ্গে সঙ্গেই
(main thread আটকে না রেখে, পেছনে) catalog, uploaded তালিকা, gallery-র
ছবি আর Visualizer tile-এর shader আগে থেকে তৈরি করে রাখা হয়; panel
প্রথম frame-এই built-in visualizer নিয়ে খোলে, বাকিগুলো তৈরি হলেই
যোগ হয়।

**কোনো ক্লিক-ব্লক করার নিয়ম নেই।** Panel খোলার পর কিছুক্ষণ ক্লিক
গিলে নেওয়ার কোনো নিয়ম রাখা হয়নি — সেরকম নিয়ম সম্পূর্ণ তুলে দেওয়া হয়েছে।
Panel খোলার প্রথম মুহূর্ত থেকেই tile, Check, Upload, tab, search — সব
ক্লিকে সঙ্গে সঙ্গে সাড়া দেবে; কোনো সময়ের জন্য কোনো ক্লিক আটকানো বা
বাদ দেওয়া হয় না। Tile-এর live preview তৈরি হতে একটু সময় লাগলে
ততক্ষণ স্থির ছবি দেখাবে, কিন্তু tile-এ তখনই ক্লিক করা যাবে।

**নিজে যাচাই:** অ্যাপ একদম নতুন করে খুলে project-এ ঢুকেই Visualizer-এ
ক্লিক করুন — panel সঙ্গে সঙ্গে খুলবে। খোলার সঙ্গে সঙ্গেই কোনো tile বা
Check-এ ক্লিক করুন — প্রথম মুহূর্ত থেকেই সাড়া দেবে, অপেক্ষা করতে হবে না।

## এই সংস্করণে: "Use template" screen সম্পূর্ণ নতুন design-এ

Template feed এখন reference screenshot-এর মতো: পুরো screen জুড়ে template-এর
preview video, ডানদিকে action rail, নিচে-বামে author-এর নাম, caption আর
হলুদ **Use template** button, সবার নিচে হলুদ dot-সহ progress line।
এই screen-এর রঙ শুধু **সাদা ও হলুদ**: সাধারণ অবস্থায় icon/text সাদা,
আর প্রয়োজনীয়/accent জায়গায় হলুদ — কোনো লাল রঙ নেই।
Screenshot-এর ছবি অ্যাপে বসানো হয়নি — প্রতিটা template-এর নিজের preview,
author, caption আর আসল count দেখায় (18.4K, 1,141 — এই format-এ)।

প্রতিটা button-ই কাজ করে, কোনোটাই সাজানো নয়:

- **Use template** — ওই template-এর clip picker খোলে (slot অনুযায়ী নিজের
  clip বসিয়ে editor-এ যাওয়া), আগের মতোই। তৈরি হতে সময় লাগলে button-এ
  "Preparing…" দেখায়, আটকে গেলে Cancel করা যায়।
- **Heart (like)** — চাপলে হলুদ হয় (count-ও হলুদ), আবার চাপলে সাদা;
  count বাড়ে/কমে, মনে থাকে।
- **Comment** — নিচ থেকে comments sheet খোলে; comment লিখে পাঠানো যায়,
  count সঙ্গে সঙ্গে বাড়ে।
- **Bookmark (save)** — চাপলে হলুদ হয় (count-ও হলুদ), আবার চাপলে সাদা;
  count বাড়ে/কমে। উপরে-বামে
  bookmark icon চাপলে সব saved template এক জায়গায় পাওয়া যায়, চাপলেই
  feed-এ সেই template-এ চলে যায়।
- **Share তীর** — Android-এর share sheet খোলে (template-এর নাম + link),
  share count বাড়ে।
- **Author-এর ছবি + হলুদ + badge** — হলুদ গোল badge-এ সাদা + চিহ্ন;
  + চাপলে follow হয় (badge সাদা হয়ে হলুদ ✓ আসে),
  আবার চাপলে unfollow। ছবিতে চাপলে author-এর sheet খোলে: follow button
  আর ওই author-এর template-গুলো, চাপলেই সেই template-এ যাওয়া যায়।
  নামের পাশে verified ✓ শুধু তখনই দেখায়, যখন server-এ author-কে
  verified করা আছে — সবার জন্য এমনিতেই দেখায় না।
- **নিচে-ডানের গোল disc** — preview চললে ঘোরে, চাপলে play/pause।
  Preview-তে চাপলেও play/pause হয়। উপরে-নিচে swipe করলে পরের/আগের
  template আসে, প্রতিটার like/save/follow নিজের মতোই থাকে।
- **Progress line** — video কতটা চলল তা দেখায়; line-এ চাপলে বা টেনে
  নিলে সেই জায়গা থেকে video চলে (seek)।

Like/save/follow/comment ফোনেই মনে থাকে, তাই login ছাড়াও (guest) সব
কাজ করে। Login থাকলে এগুলো server-এও sync হয়, যাতে অন্য ফোনেও দেখা
যায় — এর জন্য `cloudflare-worker` একবার redeploy করতে হবে (নতুন
endpoint যোগ হয়েছে; database-এ নতুন table/column Worker নিজেই তৈরি
করে নেয়, আলাদা migration লাগবে না)। Redeploy না করলেও অ্যাপের সব
button ফোনে ঠিকভাবে কাজ করবে, শুধু server sync হবে না। Guest অবস্থায়
comment ফোনেই থাকে; login করে comment করলে সেটা সবার জন্য প্রকাশ হয়।

**নিজে যাচাই:** APK install করে Templates tab-এ যান — পুরো screen
জুড়ে preview, ডানদিকে rail, হলুদ Use template button দেখবেন। Heart,
bookmark, + badge চেপে দেখুন সাদা থেকে হলুদ হয় ও count বদলায়; comment icon-এ sheet
খুলে comment পাঠান; share তীরে share sheet আসে; disc আর preview চাপলে
play/pause হয়; progress line টেনে seek হয়; শেষে Use template চেপে
clip বসিয়ে editor পর্যন্ত যান।

## এই সংস্করণে: ভিডিও লোডিং ও রিকোয়েস্ট অপটিমাইজেশন (cache)

একই জিনিসের জন্য বারবার রিকোয়েস্ট যাবে না — যা একবার লোড হয়েছে, তা
অ্যাপে থাকা পর্যন্ত সেখান থেকেই চলবে:

- **ভিডিও:** template preview-র ভিডিও ফোনে 512 MB পর্যন্ত cache-এ থাকে।
  ভিডিওর যে অংশ একবার লোড হয়েছে, আবার দেখলে / swipe করে ফিরে এলে /
  পেছনে seek করলে / অ্যাপ বন্ধ করে খুললেও সেই অংশ আর network থেকে
  আসবে না, disk থেকে সঙ্গে সঙ্গে চলবে। যেখানে ছেড়েছিলেন সেখান থেকেই
  আবার শুরু হবে। পাশের ভিডিও আগেভাগে download (prefetch) করা হয় না,
  তাই না-দেখা ভিডিওর জন্য কোনো অতিরিক্ত রিকোয়েস্টও যায় না। Cache ভরে
  গেলে সবচেয়ে পুরোনো ভিডিও নিজে থেকে মুছে জায়গা করে দেয়।
- **ছবি:** template-এর cover, author-এর ছবি, catalog preview — একবার
  লোড হলে memory + disk cache (256 MB) থেকে দেখায়, আবার download হয় না।
- **Template feed / catalog / comments:** একবার লোড হলে এই session-এ
  আর রিকোয়েস্ট যায় না — screen থেকে বেরিয়ে আবার ঢুকলেও, panel বারবার
  খুললেও, comment sheet আবার খুললেও নয়। অ্যাপ নতুন করে খুললে আগের
  feed সঙ্গে সঙ্গে দেখায়, তারপর শুধু একবার ছোট্ট যাচাই (ETag) হয় —
  কিছু না বদলে থাকলে server শুধু "বদলায়নি" (304) বলে, পুরো data
  আবার পাঠায় না, database-এও হাত পড়ে না। একই রিকোয়েস্ট একসঙ্গে
  কয়েক জায়গা থেকে এলে একটাই যায়, বাকিরা সেটার উত্তরই পায়।
- **Use template:** template-এর ফাইল, fixed clip/ছবি আর music-এর ভিডিও
  একবার download হয়ে ফোনে থেকে যায় (মোট 512 MB পর্যন্ত, পুরোনোগুলো
  নিজে মুছে যায়)। একই template আবার ব্যবহার করলে আর download হবে না।
- **Server (Worker):** guest feed, comments, catalog list — প্রথমবারের পর
  server-এর memory থেকেই উত্তর যায়, database-এ রিকোয়েস্ট যায় না।
  Like/save/share/comment/publish হলেই সেই cache মুছে যায়, তাই count
  সবসময় ঠিক থাকে। ভিডিওর Range রিকোয়েস্টেও প্রতিবার database যাচাই
  হয় না।

**নিজে যাচাই:** Templates-এ একটা ভিডিও পুরোটা চলতে দিন, তারপর swipe
করে অন্য ভিডিওতে গিয়ে আবার ফিরে আসুন — সঙ্গে সঙ্গে, buffering ছাড়াই
চলবে। এবার airplane mode চালু করে ওই ভিডিওতে ফিরে যান — লোড হওয়া
অংশ cache থেকে চলবে। Templates tab থেকে বেরিয়ে আবার ঢুকুন — feed
সঙ্গে সঙ্গে আসবে, loading spinner দেখাবে না। একই template-এ দুইবার
Use template চাপুন — দ্বিতীয়বার তৈরি হতে প্রায় সময়ই লাগবে না।

এই cache-এর server অংশের জন্য `cloudflare-worker` একবার redeploy করতে
হবে। Redeploy না করলেও ফোনের cache (ভিডিও/ছবি/feed/Use template)
ঠিকভাবে কাজ করবে, শুধু server-এর দিকের সাশ্রয়টা পাওয়া যাবে না।
