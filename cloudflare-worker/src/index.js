// STANDALONE entry point (use only if you deploy this as its own Worker).
// If you already have a Worker serving your media, DO NOT replace it:
// copy src/auth.js next to it and add the 3 lines shown in auth.js.
import { handleAuth } from "./auth.js";
import { handleTemplates } from "./templates.js";
import { handleCatalog } from "./catalog.js";

export default {
  async fetch(request, env, ctx) {
    const res = await handleAuth(request, env, ctx);
    if (res) return res;
    const tpl = await handleTemplates(request, env, ctx);
    if (tpl) return tpl;
    const cat = await handleCatalog(request, env, ctx);
    if (cat) return cat;
    return new Response("CutFlow auth worker", { status: 200 });
  },
};
