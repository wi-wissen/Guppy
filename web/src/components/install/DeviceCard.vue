<script lang="ts">
import { defineComponent, type PropType } from "vue";
import { type DeviceIdentity, deviceName, isDeviceNameShort, isNamePart, type Role } from "../../config/package";
import AppIcon from "../AppIcon.vue";

/** Room, number and role of the next tablet. */
export default defineComponent({
  name: "DeviceCard",
  components: { AppIcon },
  props: {
    modelValue: { type: Object as PropType<DeviceIdentity>, required: true },
    used: Boolean,
    disabled: Boolean,
  },
  emits: { "update:modelValue": (value: DeviceIdentity) => value !== null },
  data: () => ({ parts: ["room", "number"] as const, roles: ["pupil", "teacher"] as const }),
  computed: {
    name(): string {
      return isNamePart(this.modelValue.room) && isNamePart(this.modelValue.number) ? deviceName(this.modelValue) : "";
    },
    tooLong(): boolean {
      return this.name !== "" && !isDeviceNameShort(this.modelValue);
    },
  },
  methods: {
    invalid(part: "room" | "number"): boolean {
      return this.modelValue[part] !== "" && !isNamePart(this.modelValue[part]);
    },
    change(change: Partial<DeviceIdentity>): void {
      this.$emit("update:modelValue", { ...this.modelValue, ...change });
    },
    typed(part: "room" | "number", event: Event): void {
      this.change({ [part]: (event.target as HTMLInputElement).value });
    },
    chooseRole(role: Role): void {
      this.change({ role });
    },
  },
});
</script>

<template>
  <section class="card" aria-labelledby="device-title">
    <h2 id="device-title" class="mb-4 text-xl">{{ $t.install.device }}</h2>
    <div class="grid grid-cols-2 gap-3">
      <div v-for="part in parts" :key="part">
        <label :for="part" class="mb-1 block text-sm font-semibold">{{ $t.install[part] }}</label>
        <input
          :id="part" class="field" type="text" autocomplete="off" autocapitalize="none" spellcheck="false" maxlength="62"
          :placeholder="part === 'room' ? 'r204' : '01'" :value="modelValue[part]" :disabled="disabled"
          :aria-invalid="invalid(part)" aria-describedby="name-rule" @input="typed(part, $event)"
        >
      </div>
    </div>
    <p id="name-rule" class="mt-1 text-sm" :class="invalid('room') || invalid('number') || tooLong ? 'text-error' : 'text-on-surface-variant'">
      {{ tooLong ? $t.install.nameLong : $t.install.nameRule }}
    </p>

    <fieldset class="mt-4" :disabled="disabled">
      <legend class="mb-1 text-sm font-semibold">{{ $t.install.role }}</legend>
      <div class="flex overflow-hidden rounded-full border border-outline">
        <label
          v-for="role in roles" :key="role"
          class="flex min-h-12 grow cursor-pointer items-center justify-center gap-2 px-3 text-center font-semibold not-first:border-l not-first:border-outline has-focus-visible:outline-3 has-focus-visible:-outline-offset-3 has-focus-visible:outline-primary"
          :class="modelValue.role === role ? 'bg-primary-container text-on-primary-container' : ''"
        >
          <input class="sr-only" type="radio" name="role" :value="role" :checked="modelValue.role === role" @change="chooseRole(role)">
          <AppIcon v-if="modelValue.role === role" name="check" class="size-5" />{{ $t.install[role] }}
        </label>
      </div>
      <p class="mt-1 text-sm text-on-surface-variant">{{ modelValue.role === "teacher" ? $t.install.teacherHint : $t.install.pupilHint }}</p>
    </fieldset>

    <p v-if="name && !tooLong" class="mt-4 flex items-center gap-2">
      <AppIcon name="badge" class="text-on-surface-variant" />{{ $t.install.deviceName }}: <strong data-testid="device-name">{{ name }}</strong>
    </p>
    <div role="status">
      <p v-if="used" class="mt-2 flex items-start gap-2 text-sm text-error"><AppIcon name="warning" class="size-5" />{{ $t.install.nameUsed(name) }}</p>
    </div>
  </section>
</template>
