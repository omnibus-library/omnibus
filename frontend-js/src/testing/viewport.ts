/** Storybook's viewport globals and options that draw a story in a window `width` pixels wide. */
export const atWidth = (width: number) =>
  ({
    globals: { viewport: { value: "window", isRotated: false } },
    parameters: {
      viewport: {
        options: {
          window: {
            name: "Window",
            styles: { width: `${width}px`, height: "900px" },
          },
        },
      },
    },
  }) as const;
