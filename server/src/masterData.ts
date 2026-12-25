import { Gewerk, ListeningTimes } from "./types.js";

// Stammdaten für Web, iPhone und Android. Alle holen sie über GET /api/config: Was hier
// geändert wird, gilt nach dem Neustart des Servers überall, ohne App-Update.

/**
 * `id` steht in gespeicherten Cues, Aufgaben und Passwörtern und darf sich nicht ändern.
 * `positions` gilt, solange in den Einstellungen keine eigene Liste gepflegt ist.
 */
export const GEWERKE: Gewerk[] = [
  { id: "licht", label: "Licht", glyph: "☀", color: "#f59e0b", positions: ["Stellwerk", "Verfolger 1", "Verfolger 2"] },
  { id: "ton", label: "Ton", glyph: "♪", color: "#3b82f6", positions: ["Monitor", "FOH", "Radioraum"] },
  { id: "buehne", label: "Bühne", glyph: "◑", color: "#a855f7", positions: ["Bühnenmeister", "Seite Links", "Seite Rechts", "Schnürboden"] },
  { id: "regie", label: "Regie", glyph: "◎", color: "#2dd4bf", positions: ["Inspizient", "Regie-Pult"] },
  { id: "video", label: "Video", glyph: "▦", color: "#ec4899", positions: ["Projektion"] },
];

export const LISTENING: ListeningTimes = {
  afterLastCue: 5 * 60,
  pause: 45 * 60,
  waiting: 2 * 3600,
  maximum: 4 * 3600,
};
