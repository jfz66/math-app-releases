import type { CapacitorConfig } from "@capacitor/cli";

// Identifiant différent de l'ancienne version Expo (com.jfz66.mathApp) : les deux peuvent cohabiter sur le téléphone.
const config: CapacitorConfig = {
  appId: "com.jfz66.mathapp.web",
  appName: "MathApp",
  webDir: "dist"
};

export default config;
