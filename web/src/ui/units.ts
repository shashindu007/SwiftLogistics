const ONE_DIGIT = new Intl.NumberFormat('en-GB', { maximumFractionDigits: 1 })

/** The platform works with whole grams and meters. People read kilograms and kilometers. */
export function showKilograms(grams: number): string {
  return `${ONE_DIGIT.format(grams / 1000)} kg`
}

export function showKilometers(meters: number): string {
  return `${ONE_DIGIT.format(meters / 1000)} km`
}
