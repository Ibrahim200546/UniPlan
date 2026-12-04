import { createHandler } from "./worker.mjs";

Deno.serve(createHandler((key: string) => Deno.env.get(key)));
