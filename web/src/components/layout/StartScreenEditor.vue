<script lang="ts">
import { defineComponent, markRaw, type PropType } from "vue";
import AppIcon from "../AppIcon.vue";
import CableReader from "./CableReader.vue";
import ChoiceList from "./ChoiceList.vue";
import ItemTile from "./ItemTile.vue";
import SetEditor from "./SetEditor.vue";
import TilePicture from "./TilePicture.vue";
import { MAX_DOCK, MAX_NAME } from "../../config/home";
import { APP } from "../../config/checks";
import type { Problem } from "../../config/json";
import {
  type AppSet, choices, type Choice, combine, comesByItself, dissolve, emptyLayout, type Entry, type Folder, folderAt, inKiosk, isAddress, isFolder,
  itemKey, itemProblems, keyOf, type Layout, listedApps, type ListKey, listOf, newFolder, NO_APPS, place, placedKeys, positionOf,
  entriesOf, gridPage, isOnPages, pagesOf, readLayout, remove, renameFolder, shift, suggestFolders, toNewPage, writeLayout,
} from "../../layout/model";
import type { TabletConnector } from "../../tablet/tablet";
import { type Difference, difference, type Found, isSame, onlyMissing, readArrangement, strangers, takeOver } from "../../layout/takeover";

const PER_PAGE = 24;
/** Movements up to this are a click. */
const DRAG_FROM = 6;
/** A tile held over the button of a page turns to it. */
const TURN_AFTER = 500;
/** So close to the edge of the window a dragged tile scrolls the page. */
const EDGE = 48;

/** One look at the pages: a page of the school, or what of it does not fit on one screen. */
interface Screen {
  /** Which page of the school. */
  page: number;
  name: string;
  entries: Entry[];
  /** Apps that the tablet adds behind them by itself. */
  more: string[];
}

interface Drop {
  list: ListKey | "store";
  key: string | null;
  mark: "before" | "after" | "into";
}

/** Not part of the data: nothing on the page depends on where a drag began. */
interface Grip {
  item: Entry;
  x: number;
  y: number;
}

/**
 * Arranges the start screen: by dragging, by keyboard, or with the buttons of the chosen tile. The file is the only
 * place where the result goes: every step makes a new android.json.
 */
export default defineComponent({
  name: "StartScreenEditor",
  components: { AppIcon, CableReader, ChoiceList, ItemTile, SetEditor, TilePicture },
  props: {
    android: { type: Object as PropType<Uint8Array | null>, default: null },
    desktop: { type: Object as PropType<Uint8Array | null>, default: null },
    disabled: Boolean,
    /** On the page of its own: how to reach a tablet, null without USB. Elsewhere the page may be busy with one. */
    connector: { type: Function as PropType<(() => Promise<TabletConnector>) | null>, default: undefined },
  },
  emits: { change: (_android: Uint8Array) => true },
  data: () => ({
    maxName: MAX_NAME,
    maxDock: MAX_DOCK,
    layout: emptyLayout() as Layout,
    readable: true,
    /** What this editor made itself: no reason to start over. */
    own: null as Uint8Array | null,
    past: [] as Layout[],
    /** Folders that were proposed and wait for a yes. */
    proposal: null as Layout | null,
    /** The proposal comes from a tablet. */
    taken: null as { found: Found; strangers: Choice[]; leaveOut: string[] } | null,
    takeProblems: [] as Problem[],
    /** What the last tablet calls its apps: only to show, for apps the files of the school do not list. */
    tabletNames: new Map() as ReadonlyMap<string, string>,
    takeNote: "",
    /** Typed by a person, and not placed yet. */
    typed: [] as string[],
    selected: null as string | null,
    folder: null as string | null,
    page: 0,
    grip: null as Grip | null,
    dragging: null as { item: Entry; x: number; y: number } | null,
    drop: null as Drop | null,
    dragged: false,
    scrolling: 0,
    turning: null as { page: number; timer: number } | null,
    message: "",
    newItem: "",
    itemProblems: [] as Problem[],
    folderName: "",
    nameWrong: false,
  }),
  computed: {
    shown(): Layout {
      return this.proposal ?? this.layout;
    },
    /** Neither a drag nor a button may work on a proposal or under a running setup. */
    still(): boolean {
      return this.disabled || this.proposal !== null;
    },
    all(): Choice[] {
      const known = choices(this.android, this.desktop, this.proposal ?? this.layout);
      const keys = new Set(known.map((it) => itemKey(it.item)));
      return [...known, ...choices(NO_APPS, null, { ...emptyLayout(), grid: this.typed }).filter((it) => !keys.has(itemKey(it.item)))]
        .map(this.named);
    },
    /** What a kiosk or a set can hold: the files of the tablet as well. */
    pickable(): Choice[] {
      return [{ item: APP, label: this.$t.layout.myFiles, loose: false }, ...this.all];
    },
    kioskKeys(): string[] {
      return this.layout.kiosk.items.map(itemKey);
    },
    /** What the tablets would really show. */
    kioskCount(): number {
      return this.pickable.filter((it) => this.kioskKeys.includes(itemKey(it.item)) && inKiosk(it)).length;
    },
    /** Those with a tick of their own. */
    listed(): { id: string; label: string }[] {
      return listedApps(this.android).map((id) => ({ id, label: this.labels.get(id) ?? id }));
    },
    labels(): ReadonlyMap<string, string> {
      return new Map(this.all.map((it) => [itemKey(it.item), it.label]));
    },
    store(): Choice[] {
      const placed = placedKeys(this.shown);
      return this.all.filter((it) => !placed.has(itemKey(it.item)));
    },
    /** The first page has one place less: "Settings" stands there. */
    pages(): Screen[] {
      const pages = pagesOf(this.shown);
      const screens: Screen[] = [];
      const behind = comesByItself(this.android, this.shown);
      pages.forEach((entries, page) => {
        const more = page === pages.length - 1 ? behind : [];
        for (let at = 0, part = 0; at < entries.length + more.length || part === 0; part++) {
          const room = screens.length ? PER_PAGE : PER_PAGE - 1;
          const name = pages.length > 1 ? `${page + 1}${"+".repeat(part)}` : String(part + 1);
          screens.push({ page, name, entries: entries.slice(at, at + room), more: more.slice(Math.max(0, at - entries.length), Math.max(0, at + room - entries.length)) });
          at += room;
        }
      });
      return screens;
    },
    /** The list that is dropped on. */
    pageList(): ListKey {
      return this.shown.breaks.length ? gridPage(this.pages[this.page]?.page ?? 0) : "grid";
    },
    canHaveNewPage(): boolean {
      return this.chosen !== null && toNewPage(this.layout, this.chosen.entry) !== null;
    },
    open(): Folder | null {
      return this.folder ? folderAt(this.shown, this.folder) : null;
    },
    chosen(): { entry: Entry; label: string; id: string; place: string; list: ListKey | null; loose: boolean } | null {
      if (!this.selected) return null;
      const list = listOf(this.layout, this.selected);
      const folder = folderAt(this.layout, this.selected);
      const choice = this.all.find((it) => itemKey(it.item) === this.selected);
      if (!folder && !choice) return null;
      return {
        entry: folder ?? choice!.item, label: folder?.folder ?? choice!.label, id: folder ? "" : choice!.item,
        place: this.placeText(this.layout, this.selected), list, loose: !folder && choice!.loose,
      };
    },
    /** The other folders the chosen item can go into. */
    folders(): Folder[] {
      const chosen = this.chosen;
      return chosen && !isFolder(chosen.entry) ? this.layout.grid.filter(isFolder).filter((it) => keyOf(it) !== chosen.list) : [];
    },
    /** What the arrangement of the tablet changes, in words. */
    changes(): { title: string; names: string }[] {
      if (!this.taken || !this.proposal) return [];
      const t = this.$t.layout;
      const it: Difference = difference(this.layout, this.proposal);
      const names = (keys: string[]) => keys.map((key) => this.labels.get(key) ?? this.oldLabels.get(key) ?? key).join(", ");
      const stays = onlyMissing(this.layout, this.taken.found);
      return [
        { title: t.added, names: names(it.added) }, { title: t.gone, names: names(it.gone) },
        { title: t.staysMissing, names: names(stays) }, { title: t.moved, names: names(it.moved.filter((key) => !stays.includes(key))) },
        { title: t.newFolders, names: it.newFolders.join(", ") }, { title: t.goneFolders, names: it.goneFolders.join(", ") },
        { title: "", names: it.sorted ? t.sorted : "" },
        { title: "", names: it.pages ? t.pagesDiffer : "" },
        { title: "", names: it.allApps ? (this.proposal.allApps ? t.allAppsNowOn : t.allAppsNowOff) : "" },
      ].filter((line) => line.names);
    },
    /** Of what the proposal does not name any more. */
    oldLabels(): ReadonlyMap<string, string> {
      return new Map(choices(this.android, this.desktop, this.layout).map(this.named).map((it) => [itemKey(it.item), it.label]));
    },
    /** Without a tile and without "all apps" no app could be opened. */
    proposalEmpty(): boolean {
      return this.proposal !== null && !this.proposal.dock.length && !this.proposal.grid.length;
    },
    placed(): number {
      return this.layout.dock.length + this.layout.grid.length;
    },
  },
  watch: {
    android: {
      immediate: true,
      handler(bytes: Uint8Array | null) {
        if (bytes && bytes === this.own) return;
        const layout = readLayout(bytes);
        this.readable = layout !== null;
        this.layout = layout ?? emptyLayout();
        this.past = [];
        this.proposal = this.taken = null;
        this.takeProblems = [];
        this.takeNote = "";
        this.selected = this.folder = null;
        this.page = 0;
      },
    },
    open(folder: Folder | null) {
      this.folderName = folder?.folder ?? "";
      this.nameWrong = false;
    },
    "pages.length"(count: number) {
      this.page = Math.min(this.page, count - 1);
    },
  },
  beforeUnmount() {
    this.endDrag();
  },
  methods: {
    keyOf, isAddress, isFolder,
    named(it: Choice): Choice {
      return it.loose ? { ...it, label: this.tabletNames.get(it.item) ?? it.label } : it;
    },
    nameOf(entry: Entry): string {
      return isFolder(entry) ? entry.folder : this.labels.get(itemKey(entry)) ?? entry;
    },
    listName(list: ListKey): string {
      const t = this.$t.layout;
      return list === "dock" ? t.dock : list === "grid" ? t.grid : isOnPages(list) ? t.page(String(Number(list.slice(5)) + 1)) : t.inFolder(folderAt(this.shown, list)?.folder ?? "");
    },
    placeText(layout: Layout, key: string): string {
      const at = positionOf(layout, key);
      return at ? this.$t.layout.position(this.listName(at.list), at.at + 1, at.of) : this.$t.layout.notPlaced;
    },
    /** The same words again have to be read out again. */
    say(text: string): void {
      this.message = this.message === text ? `${text}\u00a0` : text;
    },

    // --- Changes

    apply(next: Layout | null, refusal?: string): boolean {
      if (!next) {
        this.say(refusal ?? this.$t.layout.noRoom);
        return false;
      }
      // Without "all apps" the last tile has to stay: otherwise no app could be opened.
      if (!next.allApps && !next.dock.length && !next.grid.length) {
        this.say(this.$t.layout.lastOne);
        return false;
      }
      this.past.push(this.layout);
      this.commit(next);
      return true;
    },
    commit(layout: Layout): void {
      this.layout = layout;
      const bytes = markRaw(writeLayout(this.android, layout));
      this.own = bytes;
      this.$emit("change", bytes);
    },
    undo(): void {
      const last = this.past.pop();
      if (!last) return;
      this.commit(last);
      if (this.folder && !folderAt(last, this.folder)) this.folder = null;
      this.say(this.$t.layout.undone);
    },
    /** After a step: the page with the tile, its new place in words, and the keyboard still on it. */
    async follow(key: string): Promise<void> {
      this.selected = key;
      const list = listOf(this.layout, key);
      if (list === "grid") this.page = this.pageOf(key);
      else if (list && list !== "dock") this.folder = list;
      this.say(`${this.chosen?.label ?? ""}: ${this.placeText(this.layout, key)}`);
      await this.focusTile(key);
    },
    pageOf(key: string): number {
      return Math.max(0, this.pages.findIndex((page) => page.entries.some((it) => keyOf(it) === key)));
    },
    async focusTile(key: string): Promise<void> {
      await this.$nextTick();
      this.tile(key)?.focus({ preventScroll: true });
    },
    tile(key: string): HTMLElement | null {
      return [...(this.$refs.root as HTMLElement).querySelectorAll<HTMLElement>("[data-key]")].find((it) => it.dataset.key === key) ?? null;
    },
    moveTo(list: ListKey): void {
      const chosen = this.chosen;
      if (!chosen) return;
      const ok = this.apply(place(this.layout, chosen.entry, { list, before: null }), list === "dock" ? this.$t.layout.dockFull : undefined);
      if (ok) void this.follow(keyOf(chosen.entry));
    },
    move(by: number): void {
      if (this.selected && this.apply(shift(this.layout, this.selected, by), this.$t.layout.atEnd)) void this.follow(this.selected);
    },
    ontoNewPage(): void {
      const chosen = this.chosen;
      if (!chosen || !this.apply(toNewPage(this.layout, chosen.entry))) return;
      void this.follow(keyOf(chosen.entry));
      this.say(`${this.$t.layout.pageMade} ${chosen.label}: ${this.placeText(this.layout, keyOf(chosen.entry))}`);
    },
    async intoNewFolder(): Promise<void> {
      const chosen = this.chosen;
      if (!chosen || isFolder(chosen.entry)) return;
      const next = newFolder(this.layout, chosen.entry, this.$t.layout.folderName);
      if (!this.apply(next)) return;
      const key = itemKey(chosen.entry);
      this.folder = listOf(this.layout, key);
      this.page = this.pageOf(this.folder!);
      this.selected = key;
      this.say(this.$t.layout.folderMade);
      await this.$nextTick();
      (this.$refs.folderName as HTMLInputElement).select();
    },
    takeOut(): void {
      const chosen = this.chosen;
      if (!chosen || !this.apply(remove(this.layout, keyOf(chosen.entry)))) return;
      this.selected = null;
      if (isFolder(chosen.entry)) this.folder = null;
      this.say(this.$t.layout.removed(chosen.label));
      void this.focusHeading();
    },
    async focusHeading(): Promise<void> {
      await this.$nextTick();
      (this.$refs.heading as HTMLElement).focus({ preventScroll: true });
    },
    rename(): void {
      const folder = this.open;
      if (!folder || this.folderName === folder.folder) return;
      const next = renameFolder(this.layout, this.folder!, this.folderName);
      this.nameWrong = next === null;
      if (!next) return;
      const wasSelected = this.selected === this.folder;
      this.apply(next);
      this.folder = keyOf({ folder: this.folderName, items: [] });
      if (wasSelected) this.selected = this.folder;
      this.say(this.$t.layout.renamed);
    },
    dissolveFolder(): void {
      if (!this.folder || !this.apply(dissolve(this.layout, this.folder))) return;
      this.selected = this.folder = null;
      this.say(this.$t.layout.dissolved);
      void this.focusHeading();
    },
    placeAll(): void {
      let next: Layout = this.layout;
      for (const it of this.store) next = place(next, it.item, { list: "grid", before: null }) ?? next;
      if (this.apply(next === this.layout ? null : next)) this.say(this.$t.layout.allPlaced);
    },
    setAllApps(event: Event): void {
      const box = event.target as HTMLInputElement;
      if (!this.apply({ ...this.layout, allApps: box.checked })) box.checked = this.layout.allApps;
    },
    setKiosk(event: Event): void {
      this.apply({ ...this.layout, kiosk: { ...this.layout.kiosk, enabled: (event.target as HTMLInputElement).checked } });
    },
    setKioskItems(keys: string[]): void {
      const items = this.pickable.filter((it) => keys.includes(itemKey(it.item))).map((it) => it.item);
      this.apply({ ...this.layout, kiosk: { ...this.layout.kiosk, items } });
    },
    kioskRefusal(choice: Choice): string {
      const t = this.$t.layout;
      const ticked = this.kioskKeys.includes(itemKey(choice.item));
      // What does not belong there can always be taken out.
      if (!inKiosk(choice)) return ticked ? "" : t.kioskNoBookmark;
      return ticked && this.layout.kiosk.enabled && this.kioskCount === 1 ? t.kioskLast : "";
    },
    setNotifying(id: string, event: Event): void {
      const others = this.layout.notifying.filter((it) => it !== id);
      this.apply({ ...this.layout, notifying: (event.target as HTMLInputElement).checked ? [...others, id] : others });
    },
    setSets(sets: AppSet[]): void {
      this.apply({ ...this.layout, sets });
    },
    add(): void {
      const item = this.newItem.trim();
      if (!item) return;
      this.itemProblems = itemProblems(item);
      if (this.itemProblems.length) return;
      const key = itemKey(item);
      this.newItem = "";
      if (listOf(this.layout, key)) {
        void this.follow(key);
        return;
      }
      if (!this.all.some((it) => itemKey(it.item) === key)) this.typed.push(item);
      if (this.apply(place(this.layout, item, { list: "grid", before: null }))) void this.follow(key);
    },

    // --- The proposal

    /** The file a tablet saved. It never becomes android.json itself. */
    async take(event: Event): Promise<void> {
      const input = event.target as HTMLInputElement;
      const file = input.files?.[0];
      if (!file) return;
      const bytes = new Uint8Array(await file.arrayBuffer());
      // Empty again, so that the same file can be chosen once more.
      input.value = "";
      this.arrange(bytes);
    },
    arrange(bytes: Uint8Array): void {
      const found = readArrangement(bytes);
      this.takeProblems = "problems" in found ? found.problems : [];
      this.takeNote = "";
      this.selected = this.folder = null;
      if ("problems" in found) return;
      const tablet = found.found;
      if (!tablet || isSame(difference(this.layout, takeOver(this.layout, tablet)))) {
        this.takeNote = tablet ? this.$t.layout.takeSame : this.$t.layout.takeNothing;
        return;
      }
      this.page = 0;
      this.tabletNames = tablet.names;
      this.taken = { found: tablet, strangers: strangers(tablet.arrangement, this.android, this.desktop, this.layout).map(this.named), leaveOut: [] };
      this.propose();
      this.say(this.$t.layout.taken);
      void this.$nextTick(() => (this.$refs.proposal as HTMLElement).focus());
    },
    /** Or in again. */
    leaveOut(it: Choice): void {
      const [key, taken] = [itemKey(it.item), this.taken!];
      taken.leaveOut = taken.leaveOut.includes(key) ? taken.leaveOut.filter((other) => other !== key) : [...taken.leaveOut, key];
      this.propose();
    },
    propose(): void {
      this.proposal = takeOver(this.layout, this.taken!.found, this.taken!.leaveOut);
    },
    suggest(): void {
      this.takeProblems = [];
      this.takeNote = "";
      const next = suggestFolders(this.layout, this.all.map((it) => it.item), this.$t.layout.categories);
      this.selected = this.folder = null;
      this.page = 0;
      this.proposal = next;
      this.say(next ? this.$t.layout.proposed : this.$t.layout.nothingToSort);
      if (next) void this.$nextTick(() => (this.$refs.accept as HTMLElement).focus({ preventScroll: true }));
    },
    decide(yes: boolean): void {
      const { proposal: next, taken } = this;
      this.proposal = this.taken = null;
      if (yes && next) this.apply(next);
      this.say(yes ? (taken ? this.$t.layout.takenDone : this.$t.layout.accepted) : this.$t.layout.discarded);
      void this.focusHeading();
    },

    // --- Choosing and the keyboard

    choose(entry: Entry): void {
      if (this.dragged || this.still) return;
      const key = keyOf(entry);
      if (this.selected === key) {
        this.selected = null;
        if (isFolder(entry)) this.folder = null;
        return;
      }
      this.selected = key;
      if (isFolder(entry)) this.folder = key;
      else if (listOf(this.layout, key) !== this.folder) this.folder = null;
      this.say(`${this.nameOf(entry)}: ${this.placeText(this.layout, key)}. ${this.$t.layout.chosenHint}`);
    },
    keydown(event: KeyboardEvent, entry: Entry): void {
      if (this.still || event.ctrlKey || event.altKey || event.metaKey) return;
      if (event.key === "Escape" && this.selected) {
        this.selected = null;
        this.say(this.$t.layout.released);
        return;
      }
      const tile = event.currentTarget as HTMLElement;
      // A row more or less: the preview is narrower on a phone.
      const row = getComputedStyle(tile.closest("ul")!).gridTemplateColumns.split(" ").length;
      const by = ({ ArrowLeft: -1, ArrowRight: 1, ArrowUp: -row, ArrowDown: row } as Record<string, number>)[event.key];
      if (!by) return;
      event.preventDefault();
      const key = keyOf(entry);
      if (this.selected === key && listOf(this.layout, key)) this.move(by);
      else this.walk(tile, by);
    },
    /** The focus goes to another tile of the same list. */
    walk(from: HTMLElement, by: number): void {
      const tiles = [...from.closest("ul")!.querySelectorAll<HTMLElement>("[data-key]")];
      const at = tiles.indexOf(from) + by;
      tiles[Math.min(Math.max(at, 0), tiles.length - 1)]?.focus();
    },

    // --- Dragging, with a mouse, a pen or a finger

    grab(event: PointerEvent, item: Entry): void {
      this.dragged = false;
      if (this.still || event.button !== 0 || this.grip) return;
      this.grip = { item, x: event.clientX, y: event.clientY };
      // The tile can leave the page while it is dragged to another one.
      (event.target as Element).releasePointerCapture?.(event.pointerId);
      window.addEventListener("pointermove", this.drag);
      window.addEventListener("pointerup", this.letGo);
      window.addEventListener("pointercancel", this.endDrag);
      window.addEventListener("keydown", this.stopByKey);
    },
    drag(event: PointerEvent): void {
      const grip = this.grip!;
      if (!this.dragging && Math.hypot(event.clientX - grip.x, event.clientY - grip.y) < DRAG_FROM) return;
      this.dragging = { item: grip.item, x: event.clientX, y: event.clientY };
      this.dragged = true;
      this.aim();
      if (!this.scrolling) this.scrolling = requestAnimationFrame(this.scroll);
    },
    /** While the tile is held at the edge, the page goes on without a movement of the mouse. */
    scroll(): void {
      const y = this.dragging?.y ?? EDGE;
      const by = y < EDGE ? -10 : y > innerHeight - EDGE ? 10 : 0;
      if (by) {
        window.scrollBy({ top: by, behavior: "instant" });
        this.aim();
      }
      this.scrolling = by ? requestAnimationFrame(this.scroll) : 0;
    },
    aim(): void {
      const { x, y } = this.dragging!;
      const under = document.elementFromPoint(x, y);
      this.drop = this.dropAt(under, x);
      const page = under?.closest<HTMLElement>("[data-page-button]")?.dataset.pageButton;
      this.turn(page === undefined ? null : Number(page));
    },
    turn(page: number | null): void {
      if (this.turning?.page === page) return;
      if (this.turning) clearTimeout(this.turning.timer);
      this.turning = page === null ? null : { page, timer: window.setTimeout(() => (this.page = page), TURN_AFTER) };
    },
    dropAt(under: Element | null, x: number): Drop | null {
      const area = (this.$refs.root as HTMLElement).contains(under) ? under?.closest<HTMLElement>("[data-list]") : null;
      if (!area) return null;
      const list = area.dataset.list!;
      const item = this.grip!.item;
      const tile = under!.closest<HTMLElement>("[data-key]");
      if (isFolder(item) && !isOnPages(list) && list !== "store") return null;
      if (!tile || list === "store") return { list, key: null, mark: "after" };
      const key = tile.dataset.key!;
      if (key === keyOf(item)) return null;
      const { left, width } = tile.getBoundingClientRect();
      const part = (x - left) / width;
      const into = isOnPages(list) && !isFolder(item) && part > 0.25 && part < 0.75;
      return { list, key, mark: into ? "into" : part < 0.5 ? "before" : "after" };
    },
    letGo(): void {
      const { dragging, drop } = this;
      this.endDrag();
      // The click that follows is none. The keyboard may choose the tile right after it.
      setTimeout(() => (this.dragged = false));
      if (!dragging || !drop) return;
      const item = dragging.item;
      const key = keyOf(item);
      if (drop.list === "store") {
        if (!listOf(this.layout, key)) return;
        this.selected = key;
        this.takeOut();
        return;
      }
      if (drop.mark === "into") {
        if (!this.apply(combine(this.layout, item as string, drop.key!, this.$t.layout.folderName))) return;
      } else {
        const before = drop.mark === "before" ? drop.key : drop.key && this.after(drop.list, drop.key);
        // Put down where it was.
        if (before === key) return;
        const full = drop.list === "dock" ? this.$t.layout.dockFull : undefined;
        if (!this.apply(place(this.layout, item, { list: drop.list, before }), full)) return;
      }
      void this.follow(key);
    },
    after(list: ListKey, key: string): string | null {
      const entries = entriesOf(this.layout, list);
      const next = entries[entries.findIndex((it) => keyOf(it) === key) + 1];
      return next === undefined ? null : keyOf(next);
    },
    stopByKey(event: KeyboardEvent): void {
      if (event.key === "Escape") this.endDrag();
    },
    endDrag(): void {
      window.removeEventListener("pointermove", this.drag);
      window.removeEventListener("pointerup", this.letGo);
      window.removeEventListener("pointercancel", this.endDrag);
      window.removeEventListener("keydown", this.stopByKey);
      cancelAnimationFrame(this.scrolling);
      this.scrolling = 0;
      this.turn(null);
      this.grip = this.dragging = this.drop = null;
    },
    /** What every tile gets, wherever it stands. */
    tileProps(entry: Entry) {
      const key = keyOf(entry);
      return {
        entry, labels: this.labels, selected: this.selected === key, disabled: this.still,
        dragged: this.dragging !== null && keyOf(this.dragging.item) === key, mark: this.drop?.key === key ? this.drop.mark : null,
        onClick: () => this.choose(entry),
        onKeydown: (event: KeyboardEvent) => this.keydown(event, entry),
        onPointerdown: (event: PointerEvent) => this.grab(event, entry),
      };
    },
    isTarget(list: string): boolean {
      return this.drop?.list === list && this.drop.key === null;
    },
  },
});
</script>

<template>
  <section ref="root" class="card" aria-labelledby="layout-title" data-testid="layout">
    <h2 id="layout-title" ref="heading" tabindex="-1" class="mb-1 text-xl">{{ $t.layout.title }}</h2>
    <p class="mb-4 text-on-surface-variant">{{ $t.layout.lead }}</p>
    <p class="sr-only" role="status" data-testid="layout-message">{{ message }}</p>

    <p v-if="!readable" class="flex items-start gap-2 text-error"><AppIcon name="warning" />{{ $t.layout.unreadable }}</p>
    <template v-else>
      <div class="mb-4 flex flex-wrap gap-2">
        <button type="button" class="btn-tonal" :disabled="still || !all.length" data-testid="suggest" @click="suggest">{{ $t.layout.suggest }}</button>
        <button type="button" class="btn-tonal" :disabled="still || !past.length" data-testid="undo" @click="undo">{{ $t.layout.undo }}</button>
        <button type="button" class="btn-tonal" :disabled="still" aria-describedby="take-hint" data-testid="take" @click="($refs.takeFile as HTMLInputElement).click()"><AppIcon name="tablet_android" />{{ $t.layout.take }}</button>
        <input ref="takeFile" type="file" hidden accept=".json" data-testid="take-file" @change="take">
      </div>
      <p id="take-hint" class="mb-4 text-sm text-on-surface-variant">{{ $t.layout.takeHint }}</p>
      <CableReader v-if="connector !== undefined" :connector="connector" :disabled="still" @read="arrange" />
      <div role="status">
        <p v-if="takeNote" class="mb-4 flex items-start gap-2 text-sm"><AppIcon name="info" class="size-5" />{{ takeNote }}</p>
      </div>
      <div v-if="takeProblems.length" class="mb-4 flex items-start gap-2 text-sm text-error" role="alert" data-testid="take-problems">
        <AppIcon name="error" class="size-5" />
        <div><p class="font-semibold">{{ $t.layout.takeProblem }}</p>
          <ul><li v-for="(it, index) in takeProblems" :key="index"><strong v-if="it.line">{{ $t.install.line(it.line) }}</strong>{{ $lang === "de" ? it.de : it.en }}</li></ul></div>
      </div>

      <div v-if="proposal" class="mb-4 rounded-2xl bg-primary-container p-4 text-on-primary-container" data-testid="proposal">
        <p ref="proposal" tabindex="-1" class="font-semibold">{{ taken ? $t.layout.taken : $t.layout.proposed }}</p>
        <p class="text-sm">{{ taken ? $t.layout.takenText : $t.layout.proposedText }}</p>
        <template v-if="taken">
          <ul class="my-3 grid gap-1 text-sm" data-testid="changes">
            <li v-for="it in changes" :key="it.title + it.names" class="wrap-anywhere"><strong v-if="it.title">{{ it.title }}: </strong>{{ it.names }}</li>
          </ul>
          <fieldset v-if="taken.strangers.length" class="my-3" data-testid="strangers">
            <legend class="text-sm font-semibold">{{ $t.layout.strangers }}</legend>
            <p class="text-sm">{{ $t.layout.strangersHint }}</p>
            <label v-for="it in taken.strangers" :key="it.item" class="flex min-h-12 items-center gap-3 text-sm">
              <input type="checkbox" class="size-5 shrink-0 accent-primary" :checked="!taken.leaveOut.includes(keyOf(it.item))" @change="leaveOut(it)">
              <span class="min-w-0 wrap-anywhere">{{ it.label }}<br><span class="text-xs">{{ isAddress(it.item) ? $t.layout.bookmark : $t.layout.app }} · {{ it.item }}</span></span>
            </label>
          </fieldset>
        </template>
        <ul v-else class="my-3 grid gap-1 text-sm">
          <li v-for="it in proposal.grid.filter(isFolder)" :key="keyOf(it)"><strong>{{ it.folder }}:</strong> {{ it.items.map(nameOf).join(", ") }}</li>
        </ul>
        <div class="flex flex-wrap gap-2">
          <button ref="accept" type="button" class="btn-filled" :disabled="proposalEmpty" data-testid="accept" @click="decide(true)">{{ $t.layout.accept }}</button>
          <button type="button" class="btn border border-current" data-testid="discard" @click="decide(false)">{{ $t.layout.discard }}</button>
        </div>
      </div>

      <div class="grid grid-cols-1 items-start gap-4 lg:grid-cols-3">
        <div class="lg:col-span-2">
          <div class="flex flex-col rounded-3xl border-8 border-navy bg-linear-to-br from-[#e6eaf2] to-[#dbe5f6] p-2 text-navy sm:p-3 [&_:focus-visible]:outline-navy">
            <ul
              class="grid min-h-88 grow grid-cols-4 content-end gap-1 rounded-2xl sm:grid-cols-6" :class="{ 'ring-2 ring-navy': isTarget(pageList) }"
              :aria-label="$t.layout.grid" :data-list="pageList" data-testid="grid"
            >
              <li v-for="entry in pages[page]?.entries ?? []" :key="keyOf(entry)" class="min-w-0"><ItemTile v-bind="tileProps(entry)" preview /></li>
              <li v-for="item in pages[page]?.more ?? []" :key="item" class="flex min-w-0 flex-col items-center gap-1 rounded-2xl border border-dashed border-navy/50 px-0.5 py-1.5 text-center" data-testid="by-itself">
                <TilePicture class="max-w-full" :items="[{ item, label: nameOf(item) }]" />
                <span class="w-full text-xs leading-tight wrap-anywhere hyphens-auto">{{ nameOf(item) }}<br><em>{{ $t.layout.byItself }}</em></span>
              </li>
              <li v-if="page === 0" class="flex min-w-0 flex-col items-center gap-1 p-1.5 text-center">
                <TilePicture icon="settings" />
                <span class="w-full text-xs leading-tight wrap-anywhere hyphens-auto">{{ $t.layout.settings }}</span>
              </li>
              <li v-if="!shown.grid.length" class="col-span-full p-4 text-center">{{ $t.layout.gridEmpty }}</li>
            </ul>
            <nav v-if="pages.length > 1" class="flex flex-wrap justify-center gap-1 py-1" :aria-label="$t.layout.pages">
              <button
                v-for="(it, index) in pages" :key="index" type="button" :data-page-button="index" :aria-current="index === page ? 'page' : undefined"
                :aria-label="$t.layout.page(it.name)" class="grid size-10 cursor-pointer place-items-center rounded-full text-sm font-semibold"
                :class="index === page ? 'bg-navy text-light' : 'bg-white/60 hover:bg-white'" @click="page = index"
              >{{ it.name }}</button>
            </nav>
            <!-- Two places are Guppy's, the other four the school's. -->
            <ul class="mt-2 grid grid-cols-6 items-start gap-1 rounded-2xl" :class="{ 'ring-2 ring-navy': isTarget('dock') }" :aria-label="$t.layout.dock" data-list="dock" data-testid="dock">
              <li v-for="it in [['tablet_android', $t.layout.classroom], ['folder', $t.layout.myFiles]] as const" :key="it[0]" :title="it[1]" class="flex min-w-0 flex-col items-center px-0.5 py-1.5 sm:px-1.5">
                <TilePicture :icon="it[0]" class="max-w-full" /><span class="sr-only">{{ it[1] }}</span>
              </li>
              <li v-for="item in shown.dock" :key="keyOf(item)" class="min-w-0"><ItemTile v-bind="tileProps(item)" preview nameless /></li>
              <li v-for="free in maxDock - shown.dock.length" :key="free" class="grid min-w-0 grid-cols-1 place-items-center px-0.5 py-1.5"><span class="aspect-square w-12 max-w-full rounded-2xl border-2 border-dashed border-navy/40" /></li>
            </ul>
          </div>
          <p class="mt-2 text-sm text-on-surface-variant">{{ $t.layout.dockEmpty }}</p>
          <p class="mt-2 text-sm text-on-surface-variant">{{ $t.layout.previewNote }} {{ $t.layout.pageOverflow }}</p>
        </div>

        <div class="grid grid-cols-1 gap-4">
          <div v-if="open" class="rounded-2xl bg-surface p-4" data-testid="folder">
            <label for="folder-name" class="mb-1 block text-sm font-semibold">{{ $t.layout.folderTitle }}</label>
            <input
              id="folder-name" ref="folderName" v-model="folderName" class="field" type="text" autocomplete="off" :maxlength="maxName" :disabled="still"
              :aria-invalid="nameWrong" aria-describedby="folder-rule" @change="rename" @keydown.enter="rename"
            >
            <p id="folder-rule" class="mt-1 text-sm" :class="nameWrong ? 'text-error' : 'text-on-surface-variant'">{{ $t.layout.nameRule }}</p>
            <ul class="my-3 grid grid-cols-3 gap-1 rounded-2xl" :class="{ 'ring-2 ring-primary': isTarget(folder!) }" :aria-label="$t.layout.inFolder(open.folder)" :data-list="folder">
              <li v-for="item in open.items" :key="keyOf(item)" class="min-w-0"><ItemTile v-bind="tileProps(item)" /></li>
            </ul>
            <button type="button" class="btn-outlined" :disabled="still" @click="dissolveFolder">{{ $t.layout.dissolve }}</button>
          </div>

          <div v-if="chosen" class="rounded-2xl bg-surface p-4" data-testid="chosen">
            <h3 class="font-semibold">{{ chosen.label }}</h3>
            <p v-if="chosen.id" class="text-sm wrap-anywhere text-on-surface-variant">{{ isAddress(chosen.id) ? $t.layout.bookmark : $t.layout.app }} · {{ chosen.id }}</p>
            <p class="text-sm text-on-surface-variant">{{ chosen.place }}</p>
            <p v-if="chosen.loose" class="mt-2 flex items-start gap-2 text-sm"><AppIcon name="info" class="size-5" />{{ $t.layout.looseHint }}</p>
            <div class="mt-3 flex flex-wrap gap-2">
              <template v-if="chosen.list">
                <button type="button" class="btn-tonal px-4" @click="move(-1)"><AppIcon name="arrow_back" />{{ $t.layout.earlier }}</button>
                <button type="button" class="btn-tonal px-4" @click="move(1)">{{ $t.layout.later }}<AppIcon name="arrow_forward" /></button>
              </template>
              <button v-if="chosen.list !== 'grid'" type="button" class="btn-tonal px-4" @click="moveTo('grid')">{{ $t.layout.toGrid }}</button>
              <button v-if="canHaveNewPage" type="button" class="btn-tonal px-4" data-testid="new-page" @click="ontoNewPage">{{ $t.layout.toNewPage }}</button>
              <template v-if="!isFolder(chosen.entry)">
                <button v-if="chosen.list !== 'dock'" type="button" class="btn-tonal px-4" @click="moveTo('dock')">{{ $t.layout.toDock }}</button>
                <button v-for="it in folders" :key="keyOf(it)" type="button" class="btn-tonal px-4" @click="moveTo(keyOf(it))">{{ $t.layout.toFolder(it.folder) }}</button>
                <button type="button" class="btn-tonal px-4" @click="intoNewFolder">{{ $t.layout.toNewFolder }}</button>
              </template>
              <button v-if="chosen.list" type="button" class="btn-outlined px-4" @click="takeOut"><AppIcon name="delete" />{{ $t.layout.remove }}</button>
            </div>
          </div>

          <div class="rounded-2xl bg-surface p-4" :class="{ 'ring-2 ring-primary': isTarget('store') }" data-list="store" data-testid="store">
            <h3 class="font-semibold">{{ shown.allApps ? $t.layout.store : $t.layout.storeByItself }}</h3>
            <p class="text-sm text-on-surface-variant">{{ all.length ? (store.length ? $t.layout.storeHint : $t.layout.storeEmpty) : $t.layout.noChoices }}</p>
            <ul v-if="store.length" class="my-3 grid max-h-96 grid-cols-3 gap-1 overflow-y-auto p-1">
              <li v-for="it in store" :key="it.item" class="min-w-0"><ItemTile v-bind="tileProps(it.item)" /></li>
            </ul>
            <button v-if="store.length" type="button" class="btn-tonal" :disabled="still" data-testid="place-all" @click="placeAll">{{ $t.layout.placeAll }}</button>
            <form class="mt-4" @submit.prevent="add">
              <label for="new-item" class="mb-1 block text-sm font-semibold">{{ $t.layout.newItem }}</label>
              <input
                id="new-item" v-model="newItem" class="field" type="text" autocomplete="off" autocapitalize="none" spellcheck="false" placeholder="org.example.app"
                :disabled="still" :aria-invalid="itemProblems.length > 0" aria-describedby="new-item-hint" @input="itemProblems = []"
              >
              <p id="new-item-hint" class="mt-1 text-sm" :class="itemProblems.length ? 'text-error' : 'text-on-surface-variant'">
                {{ itemProblems.length ? itemProblems.map((it) => $lang === "de" ? it.de : it.en).join(" ") : $t.layout.newItemHint }}
              </p>
              <button type="submit" class="btn-tonal mt-2" :disabled="still || !newItem.trim()">{{ $t.layout.add }}</button>
            </form>
          </div>
        </div>
      </div>

      <label class="mt-5 flex items-start gap-3" :class="placed || !layout.allApps ? 'cursor-pointer' : ''">
        <input
          type="checkbox" role="switch" class="mt-0.5 size-6 shrink-0 accent-primary" :checked="layout.allApps" :disabled="still || (!placed && layout.allApps)"
          data-testid="all-apps" @change="setAllApps"
        >
        <span><strong>{{ $t.layout.allApps }}</strong><br><span class="text-sm text-on-surface-variant">{{ placed ? (layout.allApps ? $t.layout.allAppsOn : $t.layout.allAppsOff) : $t.layout.allAppsNeeds }}</span></span>
      </label>

      <fieldset v-if="listed.length" class="mt-6 border-t border-outline-variant pt-5" data-testid="notifications">
        <legend class="float-left w-full text-lg font-semibold">{{ $t.layout.notifications }}</legend>
        <p class="clear-both mb-2 text-sm text-on-surface-variant">{{ $t.layout.notificationsHint }}</p>
        <div class="grid gap-x-4 sm:grid-cols-2 lg:grid-cols-3">
          <label v-for="it in listed" :key="it.id" class="flex min-h-12 min-w-0 cursor-pointer items-center gap-3">
            <input type="checkbox" class="size-5 shrink-0 accent-primary" :checked="layout.notifying.includes(it.id)" :disabled="still" @change="setNotifying(it.id, $event)">
            <TilePicture :items="[{ item: it.id, label: it.label }]" small />
            <span class="min-w-0"><span class="block truncate">{{ it.label }}</span><span v-if="it.id === 'org.localsend.localsend_app'" class="block text-xs text-on-surface-variant">{{ $t.layout.localSendHint }}</span></span>
          </label>
        </div>
      </fieldset>

      <fieldset v-if="all.length" class="mt-6 border-t border-outline-variant pt-5" data-testid="kiosk">
        <legend class="float-left w-full text-lg font-semibold">{{ $t.layout.kiosk }}</legend>
        <p class="clear-both mb-2 text-sm text-on-surface-variant">{{ $t.layout.kioskHint }} {{ $t.layout.kioskFiles }}</p>
        <ChoiceList :choices="pickable" :model-value="kioskKeys" :note="(it) => (it.inBrowser ? $t.layout.kioskInBrowser : '')" :refusal="kioskRefusal" :disabled="still" @update:model-value="setKioskItems" />
        <p class="mt-2 text-sm text-on-surface-variant">{{ $t.layout.websiteHint }}</p>
        <label class="mt-3 flex min-h-12 items-center gap-3 font-semibold">
          <input
            type="checkbox" role="switch" class="size-6 shrink-0 accent-primary" :checked="layout.kiosk.enabled" :disabled="still || (!kioskCount && !layout.kiosk.enabled)"
            data-testid="kiosk-on" @change="setKiosk"
          >{{ $t.layout.kioskOn }}
        </label>
        <p v-if="layout.kiosk.enabled && !kioskCount" class="flex items-start gap-2 text-sm text-error" role="alert"><AppIcon name="warning" class="size-5" />{{ $t.layout.kioskEmpty }}</p>
      </fieldset>

      <SetEditor :sets="layout.sets" :choices="pickable" :disabled="still" @change="setSets" />
    </template>

    <div
      v-if="dragging" class="pointer-events-none fixed top-0 left-0 z-20 rounded-2xl bg-brand px-3 py-2 text-sm font-semibold text-on-brand shadow-lg"
      :style="{ transform: `translate(${dragging.x + 8}px, ${dragging.y + 8}px)` }" aria-hidden="true"
    >{{ nameOf(dragging.item) }}</div>
  </section>
</template>
