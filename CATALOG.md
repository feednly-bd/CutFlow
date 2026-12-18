# ইফেক্ট ও স্টিকার ক্যাটালগ (ডাটাবেজ → অ্যাপ)

## কীভাবে কাজ করে
| ধাপ | কী হয় |
|---|---|
| লোড | অ্যাপ `GET /catalog?kind=sticker\|effect` ডাকে। উত্তরে শুধু **নাম, ক্যাটেগরি, প্রিভিউয়ের ঠিকানা** আসে। কোনো ফাইল নামে না। শেষ লিস্ট ফোনে রাখা থাকে, তাই অফলাইনেও দেখা যায়। |
| দেখানো | ডিফল্ট ইফেক্ট/স্টিকারের **পরে** ডাটাবেজেরগুলো দেখায়। যেগুলো এখনও নামেনি সেগুলোর কোণায় ডাউনলোড-আইকন থাকে। |
| ডাউনলোড | ইউজার যেটায় ট্যাপ করে **শুধু সেটাই** `GET /catalog/:id/file` দিয়ে নামে, তারপর সঙ্গে সঙ্গে ব্যবহার হয়। একবার নামলে পরে অফলাইনেও কাজ করে। |
| সংরক্ষণ | অ্যাপের নিজস্ব প্রাইভেট ফোল্ডারে (`filesDir/catalog`)। গ্যালারি বা অন্য অ্যাপ দেখতে পায় না। ফাইল আগে `.part` নামে নামে, সাইজ/ফরম্যাট যাচাই হয়, তারপর রেনেম হয়। |
| সেভ | যেকোনো ইফেক্ট/স্টিকারে **চেপে ধরলে** সেভ হয় (আবার চেপে ধরলে সেভ থেকে সরে যায়)। স্টিকার প্যানেলের **Saved** ট্যাবে শুধু সেভ করা স্টিকার, ইফেক্ট প্যানেলের **Saved** ট্যাবে শুধু সেভ করা ইফেক্ট। |

ইফেক্ট দু-রকম:

1. **বিল্ট-ইন লুক** – অ্যাপে থাকা GPU শেডারগুলোর একটি (`baseEffect`) + শুরুর মান (power/speed/size/blend)।
2. **নিজস্ব শেডার ইফেক্ট** (`baseEffect = "CUSTOM"`) – ক্রিয়েটরের আপলোড করা ফাইলের (`.kt` / `.glsl` / `.frag` / `.fx` / `.json`)
   শেডার কোডই ইফেক্ট। অ্যাপে নতুন করে বিল্ড/আপডেট লাগে না।

দুই ক্ষেত্রেই প্রিভিউ (AGSL) আর এক্সপোর্ট (GLSL ES 2.0) একই কোড চালায়, তাই দুটো হুবহু এক। শেডার কোড শুধু GPU-তে ছবি আঁকে —
ফাইল, নেটওয়ার্ক বা অ্যাপের ডাটায় পৌঁছাতে পারে না; সার্ভার ও অ্যাপ দুই জায়গাতেই `uniform`, `discard`, `#extension`,
`texture2D` ইত্যাদি থাকলে ফাইল নেওয়া হয় না। কোনো কারণে শেডার চলতে না পারলে ছবি অপরিবর্তিত থাকে — কখনও অন্য কোনো লুক বসে না।

### নিজস্ব শেডার ফাইলের নিয়ম
- কোডে `vec3 fxনাম(vec2 uv, float t, float pw)` ফাংশন থাকতে হবে (সবশেষেরটি এন্ট্রি; হেল্পার ফাংশন থাকতে পারে)।
- ব্যবহারযোগ্য: `src(uv)` (ছবির রং), `t` (সময় × Speed), `pw` (Power), `uSize`, `uRes`, `uBlend`।
- `.kt` ফাইল হলে `const val GLSL = """..."""`, `SIZE_LABEL` (Size স্লাইডারের নাম) ও `DEFAULT_POWER/SPEED/SIZE/BLEND` পড়া হয়।
- কমেন্ট বাদ যায় (আচরণ বদলায় না); অ্যাপের নিজস্ব ফাংশনের নামের সঙ্গে মিলে গেলে হেল্পারের নামে `_c` বসে।
- অ্যাডমিন প্যানেলে: নতুন ইফেক্ট → ধরন = “আপলোড করা ইফেক্ট ফাইল” → ফাইল দিন → সেভ।
- একবার ডাউনলোড হলে কোড ফোনে থাকে (অফলাইনেও চলে); অন্য ফোনে প্রজেক্ট খুললে অ্যাপ আইডি দিয়ে কোড নিজেই নামিয়ে নেয়।

ডাটাবেজে তিনটি নতুন কলাম লাগে: `wrangler d1 execute MEDIA_STORAGE --remote --file=./migration_catalog_v2.sql`
(অ্যাডমিন সাইট নিজেই কলাম যোগ করে নেয়।)
স্টিকার হয় গ্লিফ (ইমোজি/লেখা, ফাইল লাগে না) অথবা ছবি (png/webp/jpeg, ১ MB পর্যন্ত)।

## সার্ভার সেটআপ (একবার)
```bash
cd cloudflare-worker
wrangler d1 execute MEDIA_STORAGE --remote --file=./migration_catalog_v1.sql   # টেবিল cutflow_catalog
wrangler d1 execute MEDIA_STORAGE --remote --file=./seed_catalog.sql           # (ঐচ্ছিক) নমুনা আইটেম
wrangler secret put CATALOG_ADMIN_KEY                                          # কমপক্ষে ১৬ অক্ষরের গোপন কী
wrangler deploy
```
আলাদা Worker না বানিয়ে আপনার আগের Worker-এ মেলাতে চাইলে `src/catalog.js` কপি করে `fetch`-এ যোগ করুন:
```js
import { handleCatalog } from "./catalog.js";
const cat = await handleCatalog(request, env, ctx); if (cat) return cat;
```

## আইটেম যোগ করা (এডমিন)
```bash
H='X-Admin-Key: <আপনার কী>'; W=https://<আপনার-worker>.workers.dev

# ইফেক্ট (baseEffect: RIPPLE, WAVY, RGB_SPLIT, RETRO_VHS, PIXELATE … src/catalog.js-এর BASE_EFFECTS)
curl -X POST $W/catalog -H "$H" -H 'Content-Type: application/json' \
  -d '{"id":"fx-wobble","kind":"effect","title":"Wobble","category":"Motion","baseEffect":"WAVY","power":0.7,"speed":1.6,"size":1.2,"blend":1}'

# গ্লিফ স্টিকার
curl -X POST $W/catalog -H "$H" -H 'Content-Type: application/json' \
  -d '{"id":"rocket","kind":"sticker","title":"Rocket","category":"Fun","glyph":"🚀"}'

# ছবির স্টিকার: আগে আইটেম, তারপর ছবি (file = আসল ছবি, preview = ছোট থাম্বনেইল, ঐচ্ছিক)
curl -X POST $W/catalog -H "$H" -H 'Content-Type: application/json' \
  -d '{"id":"cat1","kind":"sticker","title":"Cat","category":"Fun","assetType":"image","glyph":"🐱"}'
curl -X PUT $W/catalog/cat1/file    -H "$H" --data-binary @cat.png
curl -X PUT $W/catalog/cat1/preview -H "$H" --data-binary @cat_small.png

curl -X DELETE $W/catalog/cat1 -H "$H"      # মুছে ফেলা; "status":"hidden" দিয়ে POST করলে শুধু লুকানো
```
ইফেক্টের জন্য প্রিভিউ-ছবি না দিলে অ্যাপ নিজেই শেডার দিয়ে লাইভ প্রিভিউ আঁকে।

## আগে থেকে অন্য টেবিলে ডাটা থাকলে
অ্যাপ শুধু `/catalog` API-র JSON-এর সঙ্গে কথা বলে। আপনার আগের টেবিল থেকে `cutflow_catalog`-এ কপি করুন
(`INSERT INTO cutflow_catalog (...) SELECT ... FROM <আপনার_টেবিল>`), অথবা `src/catalog.js`-এর `SELECT`/`publicItem` সেই টেবিলের কলামে মিলিয়ে নিন।

## ফন্ট টেমপ্লেট (অ্যানিমেটেড টেক্সট ডিজাইন)
টেক্সট প্যানেলে **Font Template** বাটন (Upload Font-এর বাঁ পাশে)। চাপলে নিউজ-টাইটেল ধরনের অ্যানিমেটেড ডিজাইনের গ্রিড খোলে; প্রতিটি টাইল নিজের ডিজাইনে ঢোকা-বেরোনোর অ্যানিমেশন লুপে চালায়। টাইলে ট্যাপ করলে নির্বাচিত টেক্সটে সঙ্গে সঙ্গে বসে যায় (লেখা, অবস্থান, সময় বদলায় না)।

- অ্যাপের নিজস্ব ১৪টি টেমপ্লেট আগে দেখায়, তারপর ডাটাবেজেরগুলো (`kind = "fonttemplate"`)। নতুন টেমপ্লেট আপলোড করলে অ্যাপ আপডেট ছাড়াই দেখা যায়; শেষ লিস্ট ফোনে রাখা থাকে (অফলাইনেও দেখা যায়)।
- টেমপ্লেট শুধু ডাটা (ফন্ট, রং, ব্যাকগ্রাউন্ড, শ্যাডো, ঢোকা/বেরোনোর অ্যানিমেশন); কোনো কোড নামে না। প্রিভিউ ও এক্সপোর্ট একই কোডে আঁকে, তাই হুবহু এক।
- ছোট JSON লিস্টের সঙ্গেই আসে, তাই আলাদা ডাউনলোড লাগে না।
- ডাটাবেজে একটি নতুন কলাম: `wrangler d1 execute MEDIA_STORAGE --remote --file=./migration_catalog_v3.sql`

```bash
curl -X POST $W/catalog -H "$H" -H 'Content-Type: application/json' -d '{
  "id":"ft-news-red","kind":"fonttemplate","title":"News Red","category":"News",
  "style":{
    "font":"bebas","color":"#FFFFFF","bold":true,"size":32,"align":"center",
    "bg":{"style":"BOX","color":"#D50000","opacity":1,"padding":10,"corner":4},
    "shadow":{"color":"#000000","blur":6,"opacity":0.7,"dx":2,"dy":3},
    "anim":{"in":"SLIDE_LEFT","out":"FADE","durationMs":600},
    "sample":"BREAKING NEWS"}}'
```
| ফিল্ড | মান |
|---|---|
| `font` | jakarta, space, bebas, playfair, pacifico, mono |
| `color`, `bg.color`, `shadow.color` | `#RRGGBB` |
| `size` | ১৪–৬০ |
| `align` | left, center, right, justify |
| `bg.style` | NONE, BOX, SQUARE, PILL, HIGHLIGHT, OUTLINE (`opacity` ০–১, `padding` ০–৩০, `corner` ০–৪০) |
| `anim.in` / `anim.out` | NONE, FADE, SLIDE_UP, SLIDE_DOWN, SLIDE_LEFT, SLIDE_RIGHT, ZOOM_IN, ZOOM_OUT, SPIN, BOUNCE (`durationMs` ১০০–২০০০) |
| `sample` | টাইলে দেখানো লেখা (ঐচ্ছিক) |

ভুল মান (অচেনা ফন্ট/অ্যানিমেশন) সার্ভার ফিরিয়ে দেয়; কিছু চুপচাপ বদলায় না। নমুনা: `seed_catalog.sql`-এর শেষে।
