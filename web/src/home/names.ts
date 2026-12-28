/** What the home page shows, by the name of the file. The texts to it stand under home.pictures in i18n. */
export const HOME_PICTURES = {
  hero: ["start"],
  featured: ["start-quick-settings"],
  tablet: ["arrange", "files-drives", "files-sign-in", "accounts-choose", "look-start-photo"],
  classroom: ["teacher-overview", "lock", "classroom-shown-window", "teacher-view-control", "start-watched"],
  apps: ["app-brave", "app-fossify", "app-localsend", "app-tooncraft", "app-procraft"],
} as const;
export type HomePicture = (typeof HOME_PICTURES)[keyof typeof HOME_PICTURES][number];
