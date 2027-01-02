import type { components, operations } from './schema'

// Short names for the types of the contract. When a field changes there, the website does not compile any more.
export type Account = components['schemas']['Account']
export type NewAccount = components['schemas']['NewAccount']
export type Order = components['schemas']['Order']
export type NewOrder = components['schemas']['NewOrder']
export type OrderStatus = components['schemas']['OrderStatus']
export type OrderPage = operations['listOrders']['responses'][200]['content']['application/json']
export type Timeline = operations['getTimeline']['responses'][200]['content']['application/json']
export type Step = components['schemas']['Step']
export type StepProblemPage = operations['listStepProblems']['responses'][200]['content']['application/json']
export type Saga = operations['getSaga']['responses'][200]['content']['application/json']
export type DeadLetter = components['schemas']['DeadLetter']
export type DeadLetterPage = operations['listDeadLetters']['responses'][200]['content']['application/json']
export type FailureMode = components['schemas']['FailureMode']
export type Switches = components['responses']['Switches']['content']['application/json']
export type LegacySystem = keyof Switches
