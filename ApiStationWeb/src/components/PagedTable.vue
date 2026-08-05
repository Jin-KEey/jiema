<template>
  <section class="paged-table" :aria-busy="loading">
    <div class="paged-table__scroll">
      <table>
        <caption class="sr-only">{{ caption }}</caption>
        <thead>
          <slot name="header"></slot>
        </thead>
        <tbody v-if="!loading && items.length">
          <tr v-for="(item, index) in items" :key="rowKey(item, index)">
            <slot name="row" :item="item" :index="index"></slot>
          </tr>
        </tbody>
      </table>
    </div>

    <div v-if="loading" class="paged-table__state" role="status">
      正在加载…
    </div>
    <div v-else-if="!items.length" class="paged-table__state">
      <strong>{{ emptyTitle }}</strong>
      <p v-if="emptyDescription">{{ emptyDescription }}</p>
    </div>

    <footer class="paged-table__footer">
      <p>共 {{ totalElements }} 条</p>
      <div class="paged-table__pagination" aria-label="分页">
        <button
          class="button button--secondary"
          type="button"
          :disabled="loading || currentPage <= 0"
          @click="$emit('pageChange', currentPage - 1)"
        >
          上一页
        </button>
        <span>第 {{ currentPage + 1 }} / {{ pageCount }} 页</span>
        <button
          class="button button--secondary"
          type="button"
          :disabled="loading || currentPage + 1 >= pageCount"
          @click="$emit('pageChange', currentPage + 1)"
        >
          下一页
        </button>
      </div>
    </footer>
  </section>
</template>

<script setup lang="ts" generic="T">
import { computed } from "vue";

const props = withDefaults(
  defineProps<{
    caption: string;
    items: readonly T[];
    page: string;
    totalElements: string;
    totalPages: string;
    loading?: boolean;
    emptyTitle?: string;
    emptyDescription?: string;
    itemKey?: (item: T, index: number) => string;
  }>(),
  {
    loading: false,
    emptyTitle: "暂无数据",
    emptyDescription: "",
    itemKey: undefined,
  },
);

defineSlots<{
  header(): unknown;
  row(props: { item: T; index: number }): unknown;
}>();

defineEmits<{
  pageChange: [page: number];
}>();

const currentPage = computed(() => safePage(props.page, 0));
const pageCount = computed(() => Math.max(1, safePage(props.totalPages, 1)));

function rowKey(item: T, index: number): string {
  return props.itemKey?.(item, index) ?? `row-${index}`;
}

function safePage(value: string, fallback: number): number {
  if (!/^\d+$/.test(value)) {
    return fallback;
  }
  const parsed = Number(value);
  return Number.isSafeInteger(parsed) ? parsed : fallback;
}
</script>
