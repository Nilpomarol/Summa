import { hashKey } from '@tanstack/react-query'

/** Whether two states of a form say the same, whatever the order of their fields. Showing the rare fields changes nothing in it. */
export const sameForm = (one: object, other: object) => hashKey([{ ...one, showOptional: null }]) === hashKey([{ ...other, showOptional: null }])
