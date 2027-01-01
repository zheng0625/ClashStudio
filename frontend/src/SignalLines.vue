<template>
  <svg class="signal-lines" viewBox="0 0 240 100" preserveAspectRatio="none" aria-hidden="true">
        <path v-for="n in 11" :key="n" :d="'M0 '+(90+n*3)+' C95 '+(108-n*4)+' 118 '+(2+n*9)+' 240 '+(25-n*4)" fill="none" stroke="currentColor" stroke-width=".8"/>
      </svg>
</template>
