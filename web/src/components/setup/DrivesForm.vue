<script lang="ts">
import { defineComponent, type PropType } from "vue";
import { newDrive, newService, readServices, type Service, writeServices } from "../../config/topics";
import AppIcon from "../AppIcon.vue";
import TextField from "./TextField.vue";
import TickBox from "./TickBox.vue";

/** The servers behind "My files", each with its drives. */
export default defineComponent({
  name: "DrivesForm",
  components: { AppIcon, TextField, TickBox },
  props: { bytes: { type: Object as PropType<Uint8Array | null>, default: null } },
  emits: { change: (bytes: Uint8Array | null) => bytes === null || bytes.length > 0 },
  data() {
    return { model: readServices(this.bytes) as Service[], sent: null as Uint8Array | null };
  },
  watch: {
    bytes(now: Uint8Array | null): void {
      if (now !== this.sent) this.model = readServices(now);
    },
  },
  methods: {
    send(): void {
      this.sent = writeServices(this.model);
      this.$emit("change", this.sent);
    },
    async addService(): Promise<void> {
      this.model.push(newService());
      await this.$nextTick();
      document.getElementById(`service-${this.model.length - 1}`)?.focus();
    },
    removeService(index: number): void {
      this.model.splice(index, 1);
      this.send();
    },
    addDrive(service: Service): void {
      service.drives.push(newDrive());
    },
    removeDrive(service: Service, index: number): void {
      service.drives.splice(index, 1);
      this.send();
    },
    /** Only one drive of all can be the personal one. */
    setPersonal(service: Service, index: number, personal: boolean): void {
      for (const it of this.model) for (const drive of it.drives) drive.personal = false;
      service.drives[index]!.personal = personal;
      this.send();
    },
  },
});
</script>

<template>
  <div>
    <p class="mb-3 text-on-surface-variant">{{ $t.drives.text }}</p>
    <ul class="grid gap-4">
      <li v-for="(service, at) in model" :key="at" class="grid gap-3 rounded-2xl bg-surface p-4" data-testid="service">
        <div class="grid gap-3 sm:grid-cols-[1fr_1fr_auto]">
          <TextField :id="`service-${at}`" v-model="service.name" :label="$t.drives.service" :hint="$t.drives.serviceText" @input="send" />
          <TextField :id="`domain-${at}`" v-model="service.domain" :label="$t.drives.domain" :hint="$t.drives.domainText" @input="send" />
          <button type="button" class="grid size-12 cursor-pointer place-items-center self-start rounded-full hover:bg-surface-high sm:mt-7" :aria-label="$t.drives.remove(service.name)" @click="removeService(at)"><AppIcon name="delete" /></button>
        </div>
        <div v-for="(drive, index) in service.drives" :key="index" class="grid gap-3 border-t border-outline-variant pt-3 sm:grid-cols-[1fr_1.5fr_auto]">
          <TextField :id="`drive-${at}-${index}`" v-model="drive.name" :label="$t.drives.drive" @input="send" />
          <TextField :id="`drive-url-${at}-${index}`" v-model="drive.url" :label="$t.drives.address" placeholder="smb://server/{user}" @input="send" />
          <button type="button" class="grid size-12 cursor-pointer place-items-center self-end rounded-full hover:bg-surface-high" :aria-label="$t.drives.remove(drive.name)" @click="removeDrive(service, index)"><AppIcon name="delete" /></button>
          <TickBox class="sm:col-span-3" :model-value="drive.personal" :label="$t.drives.personal" :text="$t.drives.personalText" @update:model-value="setPersonal(service, index, $event)" />
        </div>
        <button type="button" class="btn-tonal justify-self-start" @click="addDrive(service)">{{ $t.drives.addDrive }}</button>
      </li>
    </ul>
    <button type="button" class="btn-tonal mt-3" data-testid="add-service" @click="addService">{{ $t.drives.addService }}</button>
  </div>
</template>
