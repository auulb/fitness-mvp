import { z } from 'zod';

const envSchema = z.object({
  PORT: z.coerce.number().int().positive().default(3000),
  HOST: z.string().default('0.0.0.0'),
  DATABASE_URL: z
    .string()
    .min(1)
    .default('postgresql://postgres@127.0.0.1:55432/fitness_dev'),
  LOG_LEVEL: z.string().default('info'),
});

export const config = envSchema.parse(process.env);
