import { defineConfig, globalIgnores } from "eslint/config";
import nextVitals from "eslint-config-next/core-web-vitals";
import nextTs from "eslint-config-next/typescript";

const eslintConfig = defineConfig([
  ...nextVitals,
  ...nextTs,
  // Override default ignores of eslint-config-next.
  globalIgnores([
    // Default ignores of eslint-config-next:
    ".next/**",
    "out/**",
    "build/**",
    "next-env.d.ts",
    // Generated service worker files
    "public/swe-worker-*.js",
  ]),
  {
    rules: {
      // Downgrade to warnings — the codebase uses `any` extensively,
      // fixing all instances would be a large refactor with risk of regressions.
      "@typescript-eslint/no-explicit-any": "warn",
      "@typescript-eslint/no-unused-vars": "warn",
      "@typescript-eslint/ban-ts-comment": "warn",
      // setState in useEffect is used for safe init patterns (data fetching, localStorage reads)
      "react-hooks/set-state-in-effect": "warn",
    },
  },
]);

export default eslintConfig;

