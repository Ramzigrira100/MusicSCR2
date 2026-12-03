export type HairStyle = 'long_wavy' | 'high_ponytail' | 'braided_crown';
export type ArmorTheme = 'crimson_valkyrie' | 'emerald_ranger' | 'obsidian_knight' | 'ivory_paladin';
export type AndroidQuality = 'mobile_balanced' | 'mobile_high' | 'battery_saver';
export type HeroineClass = 'blade_dancer' | 'arcane_warden' | 'shadow_hunter';

export interface GodotProjectConfig {
  projectName: string;
  packageId: string;
  heroineName: string;
  heroineClass: HeroineClass;
  skinTone: string;
  hairColor: string;
  eyeColor: string;
  hairStyle: HairStyle;
  armorTheme: ArmorTheme;
  androidQuality: AndroidQuality;
  defaultLanguage: 'ar' | 'en';
  startingLevel: number;
}

export interface GodotFileEntry {
  path: string;
  category: 'config' | 'scene' | 'script' | 'shader' | 'docs';
  language: 'ini' | 'gdscript' | 'glsl' | 'markdown' | 'xml';
  summaryAr: string;
  content: string;
}

export const ARMOR_PALETTES: Record<
  ArmorTheme,
  {
    labelAr: string;
    primary: string;
    secondary: string;
    metal: string;
    accent: string;
    cloak: string;
  }
> = {
  crimson_valkyrie: {
    labelAr: 'درع الفالكيري القرمزي',
    primary: '#6e1d2a',
    secondary: '#261e24',
    metal: '#c4cdd9',
    accent: '#d8a24a',
    cloak: '#53131e',
  },
  emerald_ranger: {
    labelAr: 'حامية الغابات الزمردية',
    primary: '#1f4d3a',
    secondary: '#3b2b20',
    metal: '#aeb6bf',
    accent: '#d4a84f',
    cloak: '#16382a',
  },
  obsidian_knight: {
    labelAr: 'فارس السبج الأسود',
    primary: '#232834',
    secondary: '#14171f',
    metal: '#8e9aaf',
    accent: '#5bc0eb',
    cloak: '#1b202b',
  },
  ivory_paladin: {
    labelAr: 'بالادين العاج والذهب',
    primary: '#d8d5cc',
    secondary: '#3d332c',
    metal: '#e3c57a',
    accent: '#3b82f6',
    cloak: '#263859',
  },
};

export const SKIN_TONES: { id: string; labelAr: string; hex: string }[] = [
  { id: 'fair', labelAr: 'فاتح دافئ', hex: '#f0c5a8' },
  { id: 'olive', labelAr: 'قمحي متوسط', hex: '#dba582' },
  { id: 'warm_tan', labelAr: 'برونزي دافئ', hex: '#c2845d' },
  { id: 'deep', labelAr: 'أسمر عميق', hex: '#7c4c34' },
];

export const HAIR_COLORS: { id: string; labelAr: string; hex: string }[] = [
  { id: 'chestnut', labelAr: 'كستنائي داكن', hex: '#3d2318' },
  { id: 'raven', labelAr: 'أسود ليلي', hex: '#18181f' },
  { id: 'auburn', labelAr: 'نحاسي محمر', hex: '#7a2c1c' },
  { id: 'silver', labelAr: 'فضي قمرى', hex: '#cfd6e2' },
  { id: 'golden', labelAr: 'أشقر ذهبي', hex: '#c99b52' },
];

export const DEFAULT_CONFIG: GodotProjectConfig = {
  projectName: 'Ashen Valence RPG',
  packageId: 'com.ashenvalence.rpg3d',
  heroineName: 'ليلى (Lyra)',
  heroineClass: 'blade_dancer',
  skinTone: '#dba582',
  hairColor: '#3d2318',
  eyeColor: '#2d7a6e',
  hairStyle: 'long_wavy',
  armorTheme: 'crimson_valkyrie',
  androidQuality: 'mobile_balanced',
  defaultLanguage: 'ar',
  startingLevel: 1,
};
