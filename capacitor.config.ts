import type { CapacitorConfig } from "@capacitor/cli";

// Identifiant différent de l'ancienne version Expo (com.jfz66.mathApp) : les deux peuvent cohabiter sur le téléphone.
const config: CapacitorConfig = {
  appId: "com.jfz66.mathapp.web",
  appName: "MathApp",
  webDir: "dist",
  backgroundColor: "#121821",
  // Icônes de la barre d'état claires sur le fond sombre du jeu (1er janvier : noires sur le Honor) ; `Theme` les change avec le thème.
  plugins: { SystemBars: { style: "DARK" } }
};

export default config;
