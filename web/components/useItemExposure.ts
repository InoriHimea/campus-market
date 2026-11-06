"use client";

import { useEffect, useRef } from "react";
import { recordItemExposure } from "@/lib/api";

/** Record only a visible, committed element; prefetches never mount this observer. */
export function useItemExposure<T extends HTMLElement>(event: "item.browse" | "item.detail", itemId: number | null) {
  const ref = useRef<T>(null);
  const sent = useRef(new Set<string>());
  useEffect(() => {
    const element = ref.current;
    if (!element || itemId == null) return;
    const key = `${event}:${itemId}`;
    if (sent.current.has(key)) return;
    let visible = false;
    const record = () => {
      if (!visible || document.visibilityState !== "visible" || sent.current.has(key)) return;
      sent.current.add(key);
      void recordItemExposure(event, itemId);
    };
    const observer = new IntersectionObserver((entries) => {
      visible = entries.some((entry) => entry.isIntersecting);
      record();
    });
    observer.observe(element);
    document.addEventListener("visibilitychange", record);
    return () => {
      observer.disconnect();
      document.removeEventListener("visibilitychange", record);
    };
  }, [event, itemId]);
  return ref;
}
